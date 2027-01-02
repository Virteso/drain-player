package com.infesto.drain.player;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Space;
import android.widget.TextView;

import com.infesto.drain.R;
import com.infesto.drain.browse.LibraryActivity;
import com.infesto.drain.media.Library;
import com.infesto.drain.media.MediaFiles;
import com.infesto.drain.media.Track;
import com.infesto.drain.playlists.PlaylistDialogs;
import com.infesto.drain.settings.Prefs;
import com.infesto.drain.settings.SettingsActivity;
import com.infesto.drain.ui.SongMenu;
import com.infesto.drain.ui.Ui;
import com.infesto.drain.video.SubtitleView;
import com.infesto.drain.video.VideoGestures;

import java.util.List;
import java.util.Map;

/**
 * What's playing and its controls. A video fills the screen, with the controls over it for a moment after
 * a tap; it can also be swiped and double tapped to seek (see VideoGestures). It's shown by a SurfaceView, whose frames go from the hardware decoder to the display without
 * being drawn by the app.
 */
public final class PlayerActivity extends Activity implements SeekBar.OnSeekBarChangeListener, SurfaceHolder.Callback, VideoGestures.Listener {
	/** How long the controls stay over a playing video (ms). */
	private static final int CONTROLS_TIME = 3000;
	/** How long it's shown how far a double tap seeked (ms). */

	private Player player;
	/** Whether the layout is the one for videos. The fields up to swipeTarget are only for those. */
	private boolean video;
	private SurfaceView surface;
	/** The controls over the video. */
	private View overlay;
	/** Hides the last frame of the video before. */
	private View blank;
	private SubtitleView subtitles;
	/** How far a gesture seeks. */
	private TextView seekInfo;
	/** Where a swipe started, and where it seeks to when the finger is lifted (ms). */
	private int swipeStart;
	private int swipeTarget;
	private ImageView art;
	/** The title and artist; the layouts add buttons after them. */
	private LinearLayout info;
	private TextView title;
	private TextView artist;
	private SeekBar seekBar;
	private TextView elapsed;
	private TextView total;
	private ImageButton playButton;
	private ImageButton shuffleButton;
	private ImageButton repeatButton;
	private ImageButton previousButton;
	private ImageButton nextButton;
	private ImageButton moreButton;
	private boolean seeking;

	private final Runnable listener = this::update;
	private final Runnable tick = this::updatePosition;
	private final Runnable hideControls = () -> showControls(false);
	private final Runnable hideSeekInfo = () -> seekInfo.setVisibility(View.GONE);

	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);
		player = Player.get(this);
		build();
		if (state == null) openVideo(getIntent());
	}

	@Override
	protected void onNewIntent(Intent intent) {
		super.onNewIntent(intent);
		openVideo(intent);
	}

	/** Plays a video that was opened in another app, such as a file manager. */
	private void openVideo(Intent intent) {
		Uri uri = intent.getData();
		if (uri != null) Ui.inBackground(this, () -> MediaFiles.find(this, uri), player::playNow);
	}

	@Override
	protected void onActivityResult(int request, int result, Intent data) {
		if (request == SubtitleView.OPEN_FILE && result == RESULT_OK && video) subtitles.open(data.getData());
	}

	/** Rotating doesn't start the screen again, as a video would stop for it. */
	@Override
	public void onConfigurationChanged(Configuration config) {
		super.onConfigurationChanged(config);
		if (video) return;
		build();
		update();
	}

	/** Builds the layout for the current file. */
	private void build() {
		if (seekBar != null) seekBar.removeCallbacks(tick);
		if (overlay != null) overlay.removeCallbacks(hideControls);
		overlay = null;
		seeking = false;
		video = player.isVideo();
		boolean wide = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;

		LinearLayout bar = Ui.row(this);
		Ui.pad(bar, 4, 4);
		bar.addView(Ui.button(this, R.drawable.ic_arrow_back, "Back", 48, this::leave));
		Ui.fill(bar, new Space(this));
		bar.addView(Ui.button(this, R.drawable.ic_queue, "Queue", 48, () -> open(QueueActivity.class)));
		bar.addView(Ui.button(this, R.drawable.ic_playlist_add, "Add to playlist", 48, () -> {
			String path = libraryPath();
			if (path != null) PlaylistDialogs.add(this, () -> List.of(path));
		}));
		bar.addView(Ui.button(this, R.drawable.ic_settings, "Settings", 48, () -> open(SettingsActivity.class)));

		buildControls();
		if (video) buildVideo(bar);
		else buildMusic(bar, wide);
	}

	private void buildMusic(View bar, boolean wide) {
		LinearLayout times = Ui.row(this);
		Ui.pad(times, 8, 0);
		times.addView(elapsed);
		Ui.fill(times, new Space(this));
		times.addView(total);
		LinearLayout buttons = Ui.row(this);
		for (View button : new View[] {shuffleButton, previousButton, playButton, nextButton, repeatButton}) {
			if (button != shuffleButton) Ui.fill(buttons, new Space(this));
			buttons.addView(button);
		}
		info.addView(moreButton);
		LinearLayout controls = Ui.column(this);
		Ui.pad(controls, 24, 16);
		controls.addView(info);
		controls.addView(seekBar);
		controls.addView(times);
		controls.addView(buttons);

		// As large a square as fits
		art = new ImageView(this) {
			@Override
			protected void onMeasure(int widthSpec, int heightSpec) {
				int size = Math.min(MeasureSpec.getSize(widthSpec), MeasureSpec.getSize(heightSpec));
				setMeasuredDimension(size, size);
			}
		};
		Ui.round(art, 16, Ui.PANEL);

		// The art takes the room the controls leave: above them, or beside them when the screen is wide
		LinearLayout content = wide ? Ui.row(this) : Ui.column(this);
		LinearLayout.LayoutParams artSize = wide ? Ui.size(0, Ui.MATCH, 2) : Ui.size(Ui.MATCH, 0, 1);
		int margin = Ui.dp(this, wide ? 16 : 32);
		artSize.setMargins(margin, 0, wide ? 0 : margin, wide ? margin : 0);
		artSize.gravity = Gravity.TOP; // centered, its margin would move it out of the screen
		FrameLayout artArea = new FrameLayout(this);
		artArea.addView(art, new FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.CENTER));
		content.addView(artArea, artSize);
		content.addView(controls, wide ? Ui.size(0, Ui.WRAP, 3) : Ui.size(Ui.MATCH, Ui.WRAP, 0));

		LinearLayout root = Ui.column(this);
		root.addView(bar);
		Ui.fill(root, content);
		Ui.show(this, root);
		getWindow().getInsetsController().show(WindowInsets.Type.systemBars());
		setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
	}

	/** Playing in the middle, the position at the bottom, and the rest above it. */
	private void buildVideo(View bar) {
		// As large as fits in the video's shape
		surface = new SurfaceView(this) {
			@Override
			protected void onMeasure(int widthSpec, int heightSpec) {
				int width = MeasureSpec.getSize(widthSpec), height = MeasureSpec.getSize(heightSpec);
				long videoWidth = player.videoWidth(), videoHeight = player.videoHeight();
				if (videoWidth > 0 && videoHeight > 0) {
					int fitting = (int) (height * videoWidth / videoHeight);
					if (fitting <= width) width = fitting;
					else height = (int) (width * videoHeight / videoWidth);
				}
				setMeasuredDimension(width, height);
			}
		};
		surface.getHolder().addCallback(this);
		blank = new View(this);
		blank.setBackgroundColor(Color.BLACK);

		subtitles = new SubtitleView(this);
		info.addView(Ui.button(this, R.drawable.ic_subtitles, "Subtitles", 48, subtitles::choose));
		for (View button : new View[] {shuffleButton, repeatButton, moreButton}) info.addView(button);
		LinearLayout position = Ui.row(this);
		Ui.pad(position, 8, 0);
		position.addView(elapsed);
		Ui.fill(position, seekBar);
		position.addView(total);
		LinearLayout bottom = Ui.column(this);
		Ui.pad(bottom, 24, 8);
		bottom.addView(info);
		bottom.addView(position);
		LinearLayout column = Ui.column(this);
		column.addView(bar);
		Ui.fill(column, new Space(this));
		column.addView(bottom);

		LinearLayout middle = Ui.row(this);
		middle.addView(previousButton);
		middle.addView(playButton);
		middle.addView(nextButton);
		((LinearLayout.LayoutParams) playButton.getLayoutParams()).setMargins(Ui.dp(this, 32), 0, Ui.dp(this, 32), 0);

		FrameLayout controls = new FrameLayout(this);
		controls.setBackgroundColor(0x80000000);
		controls.addView(column);
		controls.addView(middle, new FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.CENTER));
		overlay = controls;

		// Between the bar and the middle, so it can be seen together with the controls
		seekInfo = Ui.text(this, "", 18, Ui.TEXT);
		seekInfo.setVisibility(View.GONE);
		Ui.round(seekInfo, 8, 0xB0000000);
		Ui.pad(seekInfo, 16, 8);
		FrameLayout.LayoutParams infoPlace = new FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
		infoPlace.topMargin = Ui.dp(this, 88);

		FrameLayout root = new FrameLayout(this);
		root.setBackgroundColor(Color.BLACK);
		root.addView(surface, new FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.CENTER));
		root.addView(blank);
		root.addView(subtitles);
		root.addView(overlay);
		root.addView(seekInfo, infoPlace);
		root.setContentDescription("Show or hide the controls");
		root.setOnClickListener(view -> showControls(overlay.getVisibility() != View.VISIBLE));
		root.setOnTouchListener(new VideoGestures(root, this));
		Ui.show(this, root, column);
		getWindow().getInsetsController().setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
	}

	/** Creates the controls, which the layouts then place. */
	private void buildControls() {
		title = Ui.line(this, "", 22, Ui.TEXT);
		artist = Ui.line(this, "", 16, Ui.DIM);
		seekBar = new SeekBar(this);
		seekBar.setContentDescription("Position");
		seekBar.setOnSeekBarChangeListener(this);
		Ui.pad(seekBar, 8, 12);
		elapsed = Ui.text(this, "", 13, Ui.DIM);
		total = Ui.text(this, "", 13, Ui.DIM);

		shuffleButton = Ui.button(this, R.drawable.ic_shuffle, "Shuffle", 48, player::toggleShuffle);
		playButton = Ui.button(this, R.drawable.ic_play, "Play", 80, () -> {
			if (player.isEmpty()) leave();
			else player.toggle();
		});
		repeatButton = Ui.button(this, R.drawable.ic_repeat, "Repeat", 48, player::cycleRepeat);
		previousButton = Ui.button(this, R.drawable.ic_previous, "Previous", 64, player::skipPrevious);
		nextButton = Ui.button(this, R.drawable.ic_next, "Next", 64, player::skipNext);
		moreButton = Ui.button(this, R.drawable.ic_more, "Options", 48, this::showMenu);

		// These line up with the bar, which is inset by its own padding
		for (View view : new View[] {title, artist}) Ui.pad(view, 8, 0);
		LinearLayout texts = Ui.column(this);
		texts.addView(title);
		texts.addView(artist);
		info = Ui.row(this);
		Ui.fill(info, texts);
	}

	/** Goes back to the library, also when opened from the notification without it. */
	private void leave() {
		if (isTaskRoot()) open(LibraryActivity.class);
		finish();
	}

	// --- Video ---

	private void showControls(boolean show) {
		overlay.setVisibility(show ? View.VISIBLE : View.GONE);
		WindowInsetsController bars = getWindow().getInsetsController();
		if (show) bars.show(WindowInsets.Type.systemBars());
		else bars.hide(WindowInsets.Type.systemBars());
		updatePosition();
		hideControlsLater();
	}

	private void hideControlsLater() {
		if (overlay == null) return;
		overlay.removeCallbacks(hideControls);
		if (player.isPlaying() && !seeking) overlay.postDelayed(hideControls, CONTROLS_TIME);
	}

	@Override
	public void onUserInteraction() {
		hideControlsLater();
	}

	private void showSeekInfo(String text) {
		seekInfo.removeCallbacks(hideSeekInfo);
		seekInfo.setText(text);
		seekInfo.setVisibility(View.VISIBLE);
	}

	/** The position moved by an offset. Stays just before the end, as reaching it would start the next video. */
	private int moved(int position, long offset) {
		return (int) Math.max(0, Math.min(position + offset, player.duration() - 1000));
	}

	@Override
	public void onMultiTap(boolean forward, int total) {
		int seconds = Prefs.tapSeek(this);
		player.seek(moved(player.position(), forward ? seconds * 1000L : seconds * -1000L));
		showSeekInfo((total > 0 ? "+" : total < 0 ? "−" : "") + seconds * Math.abs(total) + " s");
		seekInfo.postDelayed(hideSeekInfo, VideoGestures.TAP_TIME);
	}

	@Override
	public void onSwipe(long offset) {
		if (!seeking) {
			seeking = true;
			swipeStart = player.position();
		}
		swipeTarget = moved(swipeStart, offset);
		int change = swipeTarget - swipeStart;
		showSeekInfo(Ui.time(swipeTarget) + "  (" + (change < 0 ? "−" : "+") + Ui.time(Math.abs(change)) + ")");
		seekBar.setProgress(swipeTarget);
		elapsed.setText(Ui.time(swipeTarget));
	}

	@Override
	public void onSwipeEnd(boolean seek) {
		// Not if another video started meanwhile, with a new layout
		if (!seeking) return;
		seeking = false;
		hideSeekInfo.run();
		if (seek) player.seek(swipeTarget);
		else updatePosition();
		hideControlsLater();
	}

	@Override
	public void surfaceCreated(SurfaceHolder holder) {
		player.setDisplay(holder);
	}

	@Override
	public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {}

	@Override
	public void surfaceDestroyed(SurfaceHolder holder) {
		player.removeDisplay(holder);
	}

	/** The current file, or null if there's none or it only was lent by another app. */
	private String libraryPath() {
		String path = player.path();
		if (path == null || MediaFiles.isFile(path)) return path;
		Ui.toast(this, "This video isn't in the library");
		return null;
	}

	/** The current file's options. */
	private void showMenu() {
		String path = libraryPath();
		if (path == null) return;
		Ui.inBackground(this, () -> new Library(this).at(path), song -> {
			Map<String, Runnable> menu = SongMenu.of(this, song);
			menu.remove(SongMenu.PLAY_NEXT);
			menu.remove(SongMenu.ADD_TO_QUEUE);
			SongMenu.show(this, song.title, menu);
		});
	}

	/** Goes to the player, closing what's over it. */
	public static Intent intent(Context context) {
		return new Intent(context, PlayerActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
	}

	private void open(Class<? extends Activity> screen) {
		startActivity(new Intent(this, screen));
	}

	@Override
	protected void onStart() {
		super.onStart();
		Ui.applyBackground(this);
		player.addListener(listener);
		update();
		if (video) subtitles.applyStyle();
	}

	@Override
	protected void onStop() {
		super.onStop();
		player.removeListener(listener);
		// Nothing is drawn (or woken up) while the screen isn't visible
		seekBar.removeCallbacks(tick);
		if (video) subtitles.stop();
		// A video is for watching. Its sound can go on from the notification
		if (player.isVideo() && !isChangingConfigurations()) player.pause();
		player.save();
	}

	private void update() {
		if (video != player.isVideo()) build();
		Track track = player.track();
		String path = player.path();
		if (path == null) {
			title.setText("Nothing to play");
			artist.setText("Choose music in the library");
		} else {
			title.setText(player.title());
			artist.setText(track == null ? "" : track.artist);
		}

		if (video) updateVideo();
		else Ui.picture(art, track == null ? null : track.art, R.drawable.ic_note, Ui.DIM, 48);

		playButton.setImageResource(player.isPlaying() ? R.drawable.ic_pause : R.drawable.ic_play);
		playButton.setContentDescription(player.isPlaying() ? "Pause" : "Play");
		int accent = Ui.accent(this);
		Ui.tint(shuffleButton, player.isShuffled() ? accent : Ui.DIM);
		shuffleButton.setContentDescription(player.isShuffled() ? "Shuffle: on" : "Shuffle: off");
		int repeat = player.repeat();
		repeatButton.setImageResource(repeat == Player.REPEAT_ONE ? R.drawable.ic_repeat_one : R.drawable.ic_repeat);
		Ui.tint(repeatButton, repeat == Player.REPEAT_OFF ? Ui.DIM : accent);
		repeatButton.setContentDescription(repeat == Player.REPEAT_OFF ? "Repeat: off" : repeat == Player.REPEAT_ALL ? "Repeat: all" : "Repeat: one");

		seekBar.setEnabled(path != null);
		seekBar.setMax(player.duration());
		total.setText(Ui.time(player.duration()));
		updatePosition();
	}

	private void updateVideo() {
		surface.setKeepScreenOn(player.isPlaying());
		surface.requestLayout();
		subtitles.update();
		blank.setVisibility(player.hasPicture() ? View.GONE : View.VISIBLE);
		int width = player.videoWidth(), height = player.videoHeight();
		if (width > 0 && height > 0) {
			setRequestedOrientation(width > height ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE : ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT);
		}
		if (!player.isPlaying()) showControls(true);
		else hideControlsLater();
	}

	/** Shows the position, and again every second while playing. */
	private void updatePosition() {
		seekBar.removeCallbacks(tick);
		int position = player.position();
		if (!seeking) {
			seekBar.setProgress(position);
			elapsed.setText(Ui.time(position));
		}
		// Right after the shown second changes
		if (player.isPlaying() && (overlay == null || overlay.getVisibility() == View.VISIBLE)) seekBar.postDelayed(tick, 1000 - position % 1000 + 10);
	}

	// --- Dragging the seek bar: only seeks when let go ---

	@Override
	public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
		if (!fromUser) return;
		elapsed.setText(Ui.time(progress));
		// Not from a touch: the keyboard or an accessibility service
		if (!seeking) player.seek(progress);
	}

	@Override
	public void onStartTrackingTouch(SeekBar bar) {
		seeking = true;
	}

	@Override
	public void onStopTrackingTouch(SeekBar bar) {
		seeking = false;
		hideControlsLater();
		player.seek(bar.getProgress());
	}
}
