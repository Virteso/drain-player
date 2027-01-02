package com.infesto.drain.player;

import android.annotation.SuppressLint;
import android.app.ActivityManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaDataSource;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.SurfaceHolder;

import com.infesto.drain.media.History;
import com.infesto.drain.media.MediaFiles;
import com.infesto.drain.media.Track;
import com.infesto.drain.playlists.PathList;
import com.infesto.drain.settings.Prefs;
import com.infesto.drain.ui.Ui;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

/**
 * The queue and its playback, shared by the screens and {@link PlaybackService}. Main thread only.
 *
 * Decoding is left to the framework's MediaPlayer, because it picks the hardware by itself: when the
 * device's audio DSP takes the format, the compressed file is sent straight to it ("offload") and the
 * CPU mostly sleeps; anything else goes to the device's preferred codec. Offload is lost with audio
 * effects or a changed playback speed on the player, so don't add those. There's no wake lock either:
 * the system holds one itself whenever it needs the CPU to play.
 *
 * Videos are in the same queue. MediaPlayer prefers the hardware codec for them too, and its frames go
 * straight to the surface of the player's screen. In the background only their sound plays, from a player
 * that doesn't know about the pictures (see AudioOnly), so that it can be offloaded like music.
 */
public final class Player implements MediaPlayer.OnPreparedListener, MediaPlayer.OnCompletionListener,
	MediaPlayer.OnErrorListener, MediaPlayer.OnInfoListener, MediaPlayer.OnVideoSizeChangedListener, AudioManager.OnAudioFocusChangeListener {

	static final int REPEAT_OFF = 0;
	static final int REPEAT_ALL = 1;
	static final int REPEAT_ONE = 2;

	public static final AudioAttributes MUSIC = new AudioAttributes.Builder()
		.setUsage(AudioAttributes.USAGE_MEDIA)
		.setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
		.build();

	/** For reading the disk. One thread, so results arrive in order. */
	public static final ExecutorService IO = Executors.newSingleThreadExecutor();

	/** Going to the previous track restarts the current one instead after this long (ms). */
	private static final int RESTART_AFTER = 3000;

	/** The screen for a video normally appears well within this (ms). */
	private static final int SCREEN_TIMEOUT = 2000;

	@SuppressLint("StaticFieldLeak") // the application context
	private static Player instance;

	public static Player get(Context context) {
		if (instance == null) instance = new Player(context.getApplicationContext());
		return instance;
	}

	private final Context context;
	private final SharedPreferences prefs;
	private final AudioManager audio;
	private final Handler main = new Handler(Looper.getMainLooper());
	private final AudioFocusRequest focus;
	/** Keep the queue for the next start, in both orders. */
	private final File filesFile;
	private final File shuffledFile;
	private final ArrayList<Runnable> listeners = new ArrayList<>();

	/**
	 * The opened files in order, and in playing order: the same list unless shuffled. A file is never in
	 * there twice, so its path is enough to find it.
	 */
	private List<String> files = new ArrayList<>();
	private List<String> queue = files;
	private int index;
	private int queueVersion;
	private Track track;

	/** Null until something is first played. */
	private MediaPlayer current;
	private boolean prepared;
	/** Where videos are shown; null while there's no screen for them. */
	private SurfaceHolder display;
	/** Whether the current video was opened for only its sound. */
	private boolean soundOnly;
	/** Whether the current video has shown a frame. */
	private boolean hasPicture;
	/** Prepared ahead, and started by the system without a gap when the current one ends. */
	private MediaPlayer next;
	private boolean nextPrepared;
	/** Where the current track starts once prepared (ms). */
	private int startAt;

	private boolean playing;
	private boolean resumeOnFocus;
	private boolean playOnLoad;
	private boolean shuffle;
	private int repeat;
	/** Tracks in a row that couldn't be played. */
	private int failures;
	/** Counts the calls to open, to drop the results of all but the last. */
	private int openCount;

	private final Runnable stopUnseen = this::stopUnseen;

	/** Headphones unplugged or disconnected. */
	private final BroadcastReceiver noisyReceiver = new BroadcastReceiver() {
		@Override
		public void onReceive(Context context, Intent intent) {
			pause();
		}
	};

	private Player(Context context) {
		this.context = context;
		prefs = Prefs.get(context);
		audio = context.getSystemService(AudioManager.class);
		focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
			.setAudioAttributes(MUSIC)
			.setOnAudioFocusChangeListener(this, main)
			.build();
		shuffle = prefs.getBoolean(Prefs.SHUFFLE, false);
		repeat = prefs.getInt(Prefs.REPEAT, REPEAT_OFF);
		filesFile = new File(context.getFilesDir(), "queue.m3u");
		shuffledFile = new File(context.getFilesDir(), "shuffled.m3u");
		restore();
	}

	// --- State ---

	/** listener runs after every change, except the position advancing. */
	public void addListener(Runnable listener) {
		listeners.add(listener);
	}

	public void removeListener(Runnable listener) {
		listeners.remove(listener);
	}

	private void changed() {
		for (Runnable listener : new ArrayList<>(listeners)) listener.run();
	}

	boolean isEmpty() {
		return queue.isEmpty();
	}

	public boolean isPlaying() {
		return playing;
	}

	/** Playing, or only interrupted for a moment (a call, a voice message, ...). */
	boolean isActive() {
		return playing || resumeOnFocus;
	}

	boolean isShuffled() {
		return shuffle;
	}

	int repeat() {
		return repeat;
	}

	/** The current file, or null when there's none. */
	public String path() {
		return queue.isEmpty() ? null : queue.get(index);
	}

	/** The current file's tags; null while they're being read. */
	Track track() {
		return track;
	}

	/** The current file's title, or its name until that's read; empty when there's none. */
	public String title() {
		return track != null ? track.title : queue.isEmpty() ? "" : MediaFiles.title(path());
	}

	public boolean isVideo() {
		return !queue.isEmpty() && MediaFiles.isVideo(path());
	}

	/** In pixels as shown; 0 until known. */
	int videoWidth() {
		return prepared ? current.getVideoWidth() : 0;
	}

	int videoHeight() {
		return prepared ? current.getVideoHeight() : 0;
	}

	boolean hasPicture() {
		return hasPicture;
	}

	public int position() {
		return prepared ? current.getCurrentPosition() : startAt;
	}

	int duration() {
		return prepared ? current.getDuration() : track != null ? track.duration : 0;
	}

	// --- The queue ---

	/** A copy of the files in playing order. */
	public List<String> queue() {
		return new ArrayList<>(queue);
	}

	/** Changes with the queue. */
	int queueVersion() {
		return queueVersion;
	}

	/** Plays paths as the queue. The supplier runs on the IO thread, so it can search the disk. */
	public void open(Supplier<List<String>> paths) {
		int request = ++openCount;
		IO.execute(() -> {
			List<String> found = new ArrayList<>(new LinkedHashSet<>(paths.get()));
			main.post(() -> {
				if (request != openCount) return;
				if (found.isEmpty()) {
					Ui.toast(context, "Nothing to play here");
					return;
				}
				leaveCurrent();
				files = found;
				order(null);
				saveQueue();
				failures = 0;
				load(index, 0);
				play();
			});
		});
	}

	/** Brings back the queue of the last time, paused. */
	private void restore() {
		int request = ++openCount;
		String path = prefs.getString(Prefs.PATH, null);
		int position = Prefs.isOn(context, Prefs.RESUME) ? prefs.getInt(Prefs.POSITION, 0) : 0;
		IO.execute(() -> {
			List<String> found = PathList.read(filesFile);
			List<String> shuffled = PathList.read(shuffledFile);
			main.post(() -> {
				if (request != openCount || found.isEmpty()) return;
				files = found;
				if (shuffle && shuffled.size() == found.size() && shuffled.contains(path)) {
					queue = shuffled;
					index = shuffled.indexOf(path);
					queueVersion++;
				} else {
					order(path);
				}
				load(index, queue.get(index).equals(path) ? position : 0);
				if (playOnLoad) play();
				playOnLoad = false;
			});
		});
	}

	private void saveQueue() {
		List<String> ordered = new ArrayList<>(files);
		List<String> shuffled = shuffle ? queue() : List.of();
		IO.execute(() -> {
			PathList.write(filesFile, ordered);
			PathList.write(shuffledFile, shuffled);
		});
	}

	/**
	 * Puts paths after the current track or at the end, moving those that are in the queue already. The
	 * supplier runs on the IO thread.
	 */
	public void enqueue(Supplier<List<String>> paths, boolean asNext) {
		IO.execute(() -> {
			Set<String> added = new LinkedHashSet<>(paths.get());
			main.post(() -> {
				if (added.isEmpty()) {
					Ui.toast(context, "Nothing to play here");
					return;
				}
				insert(added, asNext);
				Ui.toast(context, asNext ? "Playing next" : "Added to queue");
			});
		});
	}

	/**
	 * Plays one file right away. Depending on the setting it becomes the whole queue, or goes after the
	 * current one, so the rest of the queue follows it.
	 */
	public void playNow(String path) {
		// By way of the IO thread, as the last queue may still be loading there
		IO.execute(() -> main.post(() -> {
			if (!path.equals(path())) insert(new LinkedHashSet<>(List.of(path)), true);
			jumpTo(path);
			if (Prefs.isOn(context, Prefs.TAP_CLEARS)) remove(new HashSet<>(queue));
		}));
	}

	private void insert(Set<String> added, boolean asNext) {
		String current = path();
		if (current == null) {
			files = new ArrayList<>(added);
			order(null);
			load(index, 0);
		} else {
			added.remove(current);
			insert(files, added, current, asNext);
			if (queue != files) insert(queue, added, current, asNext);
			onQueueEdited(current);
		}
		saveQueue();
	}

	private static void insert(List<String> list, Set<String> added, String current, boolean asNext) {
		list.removeAll(added);
		list.addAll(asNext ? list.indexOf(current) + 1 : list.size(), added);
	}

	/** Takes files out of the queue, except the current one. */
	void remove(Set<String> paths) {
		String current = path();
		Set<String> removed = new HashSet<>(paths);
		removed.remove(current);
		files.removeAll(removed);
		if (queue != files) queue.removeAll(removed);
		onQueueEdited(current);
		saveQueue();
	}

	private void onQueueEdited(String current) {
		index = queue.indexOf(current);
		queueVersion++;
		prepareNext();
		changed();
	}

	/** Plays a file of the queue. */
	void jumpTo(String path) {
		int target = queue.indexOf(path);
		if (target < 0) return;
		failures = 0;
		if (target != index) load(target, 0);
		play();
	}

	/** Builds the queue from the files, with path (if any) as the current one. */
	private void order(String path) {
		queueVersion++;
		int found = files.indexOf(path);
		index = Math.max(found, 0);
		queue = files;
		if (shuffle) {
			queue = new ArrayList<>(files);
			String first = found >= 0 ? queue.remove(found) : null;
			Collections.shuffle(queue);
			if (first != null) queue.add(0, first);
			index = 0;
		}
	}

	void toggleShuffle() {
		shuffle = !shuffle;
		prefs.edit().putBoolean(Prefs.SHUFFLE, shuffle).apply();
		order(path());
		saveQueue();
		prepareNext();
		changed();
	}

	void cycleRepeat() {
		repeat = (repeat + 1) % 3;
		prefs.edit().putInt(Prefs.REPEAT, repeat).apply();
		prepareNext();
		changed();
	}

	/** Index of the track that follows by itself, or -1 at the end. */
	private int following() {
		if (repeat == REPEAT_ONE) return index;
		if (index + 1 < queue.size()) return index + 1;
		return repeat == REPEAT_ALL ? 0 : -1;
	}

	void skipNext() {
		if (queue.isEmpty()) return;
		failures = 0;
		load((index + 1) % queue.size(), 0);
	}

	void skipPrevious() {
		if (queue.isEmpty()) return;
		failures = 0;
		if (position() > RESTART_AFTER) seek(0);
		else load((index + queue.size() - 1) % queue.size(), 0);
	}

	// --- Playback ---

	public void toggle() {
		if (playing) pause();
		else play();
	}

	void play() {
		if (queue.isEmpty()) {
			playOnLoad = true; // the last queue may still be loading
			return;
		}
		if (playing || audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return;
		playing = true;
		resumeOnFocus = false;
		context.registerReceiver(noisyReceiver, new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
		if (current != null && !soundOnly && wantsSoundOnly()) reopen();
		else if (current == null) prepareCurrent();
		else if (prepared) start();
		if (!PlaybackService.foreground) context.startForegroundService(new Intent(context, PlaybackService.class));
		changed();
	}

	private void start() {
		current.start();
		main.removeCallbacks(stopUnseen);
		if (isVideo() && display == null) main.postDelayed(stopUnseen, SCREEN_TIMEOUT);
	}

	/** Without its screen, a video that has no sound either would hang instead of playing. */
	private void stopUnseen() {
		if (!playing || !prepared || display != null || !isVideo()) return;
		for (MediaPlayer.TrackInfo info : current.getTrackInfo()) {
			if (info.getTrackType() == MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO) return;
		}
		pause();
	}

	void pause() {
		playOnLoad = false;
		if (!isActive()) return;
		audio.abandonAudioFocusRequest(focus);
		halt(false);
	}

	/** Stops playing; resume says to start again when the audio focus comes back. */
	private void halt(boolean resume) {
		if (playing) context.unregisterReceiver(noisyReceiver);
		playing = false;
		resumeOnFocus = resume;
		if (prepared && current.isPlaying()) current.pause();
		remember();
		save();
		changed();
	}

	void seek(int position) {
		if (prepared) seekCurrent(position);
		else startAt = position;
		if (!playing) {
			remember();
			save();
		}
		changed();
	}

	private void seekCurrent(int position) {
		// By default videos go back to their last full frame, which can be many seconds earlier
		if (isVideo()) current.seekTo(position, MediaPlayer.SEEK_CLOSEST);
		else current.seekTo(position);
	}

	/** Shows videos here from now on. */
	void setDisplay(SurfaceHolder holder) {
		display = holder;
		if (current == null) return;
		if (soundOnly && holder != null) {
			reopen();
			return;
		}
		int position = position();
		current.setDisplay(holder);
		// Shows the frame, also while paused
		if (holder != null && prepared) seekCurrent(position);
	}

	/** Whether the current file is a video that's played in the background. While the app is visible, the video's screen may be about to appear. */
	private boolean wantsSoundOnly() {
		if (!isVideo() || display != null) return false;
		ActivityManager.RunningAppProcessInfo app = new ActivityManager.RunningAppProcessInfo();
		ActivityManager.getMyMemoryState(app);
		return app.importance > ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND;
	}

	/** Opens the current file again where it is, with or without its pictures as it's needed now. */
	private void reopen() {
		startAt = position();
		releasePlayers();
		prepareCurrent();
		changed();
	}

	/** The surface is going away; not to be used anymore once this returns. */
	void removeDisplay(SurfaceHolder holder) {
		if (display == holder) setDisplay(null);
	}

	/** Pauses and frees the decoders; playing again continues from here. */
	void release() {
		pause();
		startAt = position();
		releasePlayers();
	}

	/** Remembers what's playing for the next start. */
	void save() {
		if (!queue.isEmpty()) prefs.edit().putString(Prefs.PATH, path()).putInt(Prefs.POSITION, position()).apply();
	}

	/** Stores how far the current file was played, if it's a video. */
	private void remember() {
		if (prepared && isVideo()) History.save(context, path(), current.getCurrentPosition(), current.getDuration());
	}

	/** Before another track becomes the current one. */
	private void leaveCurrent() {
		// Otherwise it was remembered when it was paused, and may have been removed from the history since
		if (playing) remember();
		releasePlayers();
	}

	/** Makes a track the current one; a video continues where it was stopped if position is 0. While paused it's only shown, and prepared once played. */
	private void load(int newIndex, int position) {
		leaveCurrent();
		index = newIndex;
		startAt = position == 0 && isVideo() ? History.position(context, path()) : position;
		if (playing) prepareCurrent();
		onTrackChanged();
	}

	private void onTrackChanged() {
		String path = path();
		track = null;
		save();
		changed();
		boolean withArt = Prefs.isOn(context, Prefs.ART);
		IO.execute(() -> {
			Track read = new Track(context, path, withArt);
			main.post(() -> {
				if (!path.equals(path())) return;
				track = read;
				changed();
			});
		});
	}

	/** Reads the current track's tags again, after the album art setting changed. */
	public void reloadTrack() {
		if (!queue.isEmpty()) onTrackChanged();
	}

	private void releasePlayers() {
		prepared = false;
		hasPicture = false;
		soundOnly = false;
		if (current != null) current.release();
		if (next != null) next.release();
		current = null;
		next = null;
	}

	/** A player preparing the given track, or null if its file can't be opened. */
	private MediaPlayer create(String path, boolean withoutPictures) {
		MediaPlayer player = new MediaPlayer();
		player.setAudioAttributes(MUSIC);
		player.setOnPreparedListener(this);
		player.setOnCompletionListener(this);
		player.setOnErrorListener(this);
		player.setOnInfoListener(this);
		// Seeking shows a frame while paused too, which isn't reported as the first one if it never played
		player.setOnSeekCompleteListener(sought -> {
			if (sought != current || hasPicture || display == null || !isVideo()) return;
			hasPicture = true;
			changed();
		});
		player.setOnVideoSizeChangedListener(this);
		try {
			// Music in an mkv file needs help to be offloaded too
			MediaDataSource sound = withoutPictures || path.endsWith(".mka") ? AudioOnly.open(context, path) : null;
			if (sound != null) player.setDataSource(sound);
			else if (MediaFiles.isFile(path)) player.setDataSource(path);
			else player.setDataSource(context, Uri.parse(path));
			player.prepareAsync();
			return player;
		} catch (IOException | RuntimeException e) {
			player.release();
			return null;
		}
	}

	private void prepareCurrent() {
		soundOnly = wantsSoundOnly();
		current = create(path(), soundOnly);
		if (current != null && display != null) current.setDisplay(display);
		// Posted, so a queue full of missing files doesn't recurse
		if (current == null) {
			String failed = path();
			main.post(() -> {
				if (playing && current == null && failed.equals(path())) skipFailed();
			});
		}
	}

	/** Prepares the following track, replacing the one prepared before. */
	private void prepareNext() {
		if (!prepared) return;
		if (next != null) {
			current.setNextMediaPlayer(null);
			next.release();
			next = null;
		}
		nextPrepared = false;
		int following = following();
		// Not for videos: two at once can't have the surface, and hardware decoders are few
		if (following >= 0 && !isVideo() && !MediaFiles.isVideo(queue.get(following))) next = create(queue.get(following), false);
	}

	@Override
	public void onPrepared(MediaPlayer player) {
		if (player == current) {
			prepared = true;
			failures = 0;
			if (startAt > 0) seekCurrent(startAt);
			if (playing) start();
			prepareNext();
			changed();
		} else if (player == next) {
			nextPrepared = true;
			current.setNextMediaPlayer(player);
		}
	}

	@Override
	public void onCompletion(MediaPlayer player) {
		if (player != current) return;
		if (prepared && isVideo()) {
			// The player's own position isn't reliable anymore
			History.save(context, path(), player.getDuration(), player.getDuration());
			prepared = false;
		}
		int following = following();
		if (following < 0) {
			// The end: back to the start of the queue
			pause();
			load(0, 0);
		} else if (next == null) {
			load(following, 0);
		} else {
			current.release();
			current = next;
			next = null;
			boolean same = following == index;
			index = following;
			startAt = 0;
			// Normally the system has started it already. If it's still preparing, onPrepared does
			prepared = nextPrepared;
			if (prepared) {
				if (playing && !current.isPlaying()) current.start();
				prepareNext();
			}
			if (same) changed();
			else onTrackChanged();
		}
	}

	@Override
	public boolean onError(MediaPlayer player, int what, int extra) {
		if (player == current) {
			prepared = false; // its position is lost
			skipFailed();
		} else if (player == next) {
			// Reported when its turn comes
			next.release();
			next = null;
		}
		return true;
	}

	@Override
	public boolean onInfo(MediaPlayer player, int what, int extra) {
		if (player == current && what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
			hasPicture = true;
			changed();
		}
		return false;
	}

	@Override
	public void onVideoSizeChanged(MediaPlayer player, int width, int height) {
		if (player == current) changed();
	}

	private void skipFailed() {
		Ui.toast(context, "Can't play " + MediaFiles.title(path()));
		int following = following();
		if (following < 0 || following == index || ++failures >= queue.size()) {
			releasePlayers();
			pause();
			changed();
		} else {
			load(following, 0);
		}
	}

	@Override
	public void onAudioFocusChange(int change) {
		// Short sounds (AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) need nothing: the system lowers the volume
		if (change == AudioManager.AUDIOFOCUS_GAIN) {
			if (resumeOnFocus) play();
		} else if (change == AudioManager.AUDIOFOCUS_LOSS) {
			pause();
		} else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT && playing) {
			halt(true);
		}
	}
}
