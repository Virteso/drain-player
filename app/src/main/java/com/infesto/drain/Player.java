package com.infesto.drain;

import android.annotation.SuppressLint;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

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
 */
final class Player implements MediaPlayer.OnPreparedListener, MediaPlayer.OnCompletionListener,
	MediaPlayer.OnErrorListener, AudioManager.OnAudioFocusChangeListener {

	static final int REPEAT_OFF = 0;
	static final int REPEAT_ALL = 1;
	static final int REPEAT_ONE = 2;

	static final AudioAttributes MUSIC = new AudioAttributes.Builder()
		.setUsage(AudioAttributes.USAGE_MEDIA)
		.setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
		.build();

	/** For reading the disk. One thread, so results arrive in order. */
	static final ExecutorService IO = Executors.newSingleThreadExecutor();

	/** Going to the previous track restarts the current one instead after this long (ms). */
	private static final int RESTART_AFTER = 3000;

	@SuppressLint("StaticFieldLeak") // the application context
	private static Player instance;

	static Player get(Context context) {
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
	void addListener(Runnable listener) {
		listeners.add(listener);
	}

	void removeListener(Runnable listener) {
		listeners.remove(listener);
	}

	private void changed() {
		for (Runnable listener : new ArrayList<>(listeners)) listener.run();
	}

	boolean isEmpty() {
		return queue.isEmpty();
	}

	boolean isPlaying() {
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
	String path() {
		return queue.isEmpty() ? null : queue.get(index);
	}

	/** The current file's tags; null while they're being read. */
	Track track() {
		return track;
	}

	int position() {
		return prepared ? current.getCurrentPosition() : startAt;
	}

	int duration() {
		return prepared ? current.getDuration() : track != null ? track.duration : 0;
	}

	// --- The queue ---

	/** A copy of the files in playing order. */
	List<String> queue() {
		return new ArrayList<>(queue);
	}

	/** Changes with the queue. */
	int queueVersion() {
		return queueVersion;
	}

	/** Plays paths as the queue. The supplier runs on the IO thread, so it can search the disk. */
	void open(Supplier<List<String>> paths) {
		int request = ++openCount;
		IO.execute(() -> {
			List<String> found = new ArrayList<>(new LinkedHashSet<>(paths.get()));
			main.post(() -> {
				if (request != openCount) return;
				if (found.isEmpty()) {
					toast("No music here");
					return;
				}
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
	void enqueue(Supplier<List<String>> paths, boolean asNext) {
		IO.execute(() -> {
			Set<String> added = new LinkedHashSet<>(paths.get());
			main.post(() -> {
				if (added.isEmpty()) {
					toast("No music here");
					return;
				}
				insert(added, asNext);
				toast(asNext ? "Playing next" : "Added to queue");
			});
		});
	}

	/**
	 * Plays one file right away. Depending on the setting it becomes the whole queue, or goes after the
	 * current one, so the rest of the queue follows it.
	 */
	void playNow(String path) {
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

	void toggle() {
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
		if (current == null) prepareCurrent();
		else if (prepared) current.start();
		if (!PlaybackService.foreground) context.startForegroundService(new Intent(context, PlaybackService.class));
		changed();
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
		save();
		changed();
	}

	void seek(int position) {
		if (prepared) current.seekTo(position);
		else startAt = position;
		if (!playing) save();
		changed();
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

	/** Makes a track the current one. While paused it's only shown, and prepared once played. */
	private void load(int newIndex, int position) {
		releasePlayers();
		index = newIndex;
		startAt = position;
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
			Track read = Track.read(path, withArt);
			main.post(() -> {
				if (!path.equals(path())) return;
				track = read;
				changed();
			});
		});
	}

	/** Reads the current track's tags again, after the album art setting changed. */
	void reloadTrack() {
		if (!queue.isEmpty()) onTrackChanged();
	}

	private void releasePlayers() {
		prepared = false;
		if (current != null) current.release();
		if (next != null) next.release();
		current = null;
		next = null;
	}

	/** A player preparing the given track, or null if its file can't be opened. */
	private MediaPlayer create(String path) {
		MediaPlayer player = new MediaPlayer();
		player.setAudioAttributes(MUSIC);
		player.setOnPreparedListener(this);
		player.setOnCompletionListener(this);
		player.setOnErrorListener(this);
		try {
			player.setDataSource(path);
			player.prepareAsync();
			return player;
		} catch (IOException | RuntimeException e) {
			player.release();
			return null;
		}
	}

	private void prepareCurrent() {
		current = create(path());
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
		if (following >= 0) next = create(queue.get(following));
	}

	@Override
	public void onPrepared(MediaPlayer player) {
		if (player == current) {
			prepared = true;
			failures = 0;
			if (startAt > 0) player.seekTo(startAt);
			if (playing) player.start();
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
			skipFailed();
		} else if (player == next) {
			// Reported when its turn comes
			next.release();
			next = null;
		}
		return true;
	}

	private void skipFailed() {
		toast("Can't play " + AudioFiles.title(path()));
		int following = following();
		if (following < 0 || following == index || ++failures >= queue.size()) {
			releasePlayers();
			pause();
			changed();
		} else {
			load(following, 0);
		}
	}

	private void toast(String text) {
		Toast.makeText(context, text, Toast.LENGTH_SHORT).show();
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
