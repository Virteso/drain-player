package com.infesto.drain;

import android.app.Activity;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.List;
import java.util.Map;

/** The main screen: what's playing and its controls. */
public final class PlayerActivity extends Activity implements SeekBar.OnSeekBarChangeListener {
	private Player player;
	private ImageView art;
	private TextView title;
	private TextView artist;
	private SeekBar seekBar;
	private TextView elapsed;
	private TextView total;
	private ImageButton playButton;
	private ImageButton shuffleButton;
	private ImageButton repeatButton;
	private boolean seeking;

	private final Runnable listener = this::update;
	private final Runnable tick = this::updatePosition;

	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);
		player = Player.get(this);
		boolean wide = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;

		LinearLayout bar = Ui.row(this);
		Ui.pad(bar, 4, 4);
		bar.addView(Ui.button(this, R.drawable.ic_library, "Library", 48, () -> open(LibraryActivity.class)));
		bar.addView(new View(this), Ui.size(0, 0, 1));
		bar.addView(Ui.button(this, R.drawable.ic_queue, "Queue", 48, () -> open(QueueActivity.class)));
		bar.addView(Ui.button(this, R.drawable.ic_playlist_add, "Add to playlist", 48, () -> {
			String path = player.path();
			if (path != null) PlaylistDialogs.add(this, () -> List.of(path));
		}));
		bar.addView(Ui.button(this, R.drawable.ic_settings, "Settings", 48, () -> open(SettingsActivity.class)));

		// As large a square as fits
		art = new ImageView(this) {
			@Override
			protected void onMeasure(int widthSpec, int heightSpec) {
				int size = Math.min(MeasureSpec.getSize(widthSpec), MeasureSpec.getSize(heightSpec));
				setMeasuredDimension(size, size);
			}
		};
		GradientDrawable panel = new GradientDrawable();
		panel.setColor(Ui.PANEL);
		panel.setCornerRadius(Ui.dp(this, 16));
		art.setBackground(panel);
		art.setClipToOutline(true);

		title = Ui.line(this, "", 22, Ui.TEXT);
		artist = Ui.line(this, "", 16, Ui.DIM);
		seekBar = new SeekBar(this);
		seekBar.setContentDescription("Position");
		seekBar.setOnSeekBarChangeListener(this);
		Ui.pad(seekBar, 8, 12);
		elapsed = Ui.text(this, "", 13, Ui.DIM);
		total = Ui.text(this, "", 13, Ui.DIM);
		LinearLayout times = Ui.row(this);
		times.addView(elapsed);
		times.addView(new View(this), Ui.size(0, 0, 1));
		times.addView(total);

		shuffleButton = Ui.button(this, R.drawable.ic_shuffle, "Shuffle", 48, player::toggleShuffle);
		playButton = Ui.button(this, R.drawable.ic_play, "Play", 80, () -> {
			if (player.isEmpty()) open(LibraryActivity.class);
			else player.toggle();
		});
		repeatButton = Ui.button(this, R.drawable.ic_repeat, "Repeat", 48, player::cycleRepeat);
		LinearLayout buttons = Ui.row(this);
		View[] all = {
			shuffleButton,
			Ui.button(this, R.drawable.ic_previous, "Previous", 64, player::skipPrevious),
			playButton,
			Ui.button(this, R.drawable.ic_next, "Next", 64, player::skipNext),
			repeatButton
		};
		for (View button : all) {
			if (button != shuffleButton) buttons.addView(new View(this), Ui.size(0, 0, 1));
			buttons.addView(button);
		}

		LinearLayout controls = Ui.column(this);
		Ui.pad(controls, 24, 16);
		// These line up with the bar, which is inset by its own padding
		for (View view : new View[] {title, artist, times}) Ui.pad(view, 8, 0);
		LinearLayout texts = Ui.column(this);
		texts.addView(title);
		texts.addView(artist);
		LinearLayout song = Ui.row(this);
		song.addView(texts, Ui.size(0, Ui.WRAP, 1));
		song.addView(Ui.button(this, R.drawable.ic_more, "Song options", 48, this::showMenu));
		controls.addView(song);
		controls.addView(seekBar);
		controls.addView(times);
		controls.addView(buttons);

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
		root.addView(content, Ui.size(Ui.MATCH, 0, 1));
		Ui.show(this, root);
	}

	/** The current song's options. */
	private void showMenu() {
		String path = player.path();
		if (path == null) return;
		Player.IO.execute(() -> {
			Song song = new Library(this).at(path);
			runOnUiThread(() -> {
				if (isFinishing()) return;
				Map<String, Runnable> menu = SongMenu.of(this, song);
				menu.remove(SongMenu.PLAY_NEXT);
				menu.remove(SongMenu.ADD_TO_QUEUE);
				SongMenu.show(this, song.title, menu);
			});
		});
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
	}

	@Override
	protected void onStop() {
		super.onStop();
		player.removeListener(listener);
		// Nothing is drawn (or woken up) while the screen isn't visible
		seekBar.removeCallbacks(tick);
		player.save();
	}

	private void update() {
		Track track = player.track();
		String path = player.path();
		if (path == null) {
			title.setText("Nothing to play");
			artist.setText("Choose music in the library");
		} else {
			title.setText(track != null ? track.title : AudioFiles.title(path));
			artist.setText(track == null ? "" : track.artist);
		}

		if (track != null && track.art != null) {
			art.setImageTintList(null);
			art.setPadding(0, 0, 0, 0);
			art.setScaleType(ImageView.ScaleType.CENTER_CROP);
			art.setImageBitmap(track.art);
		} else {
			Ui.pad(art, 48, 48);
			art.setScaleType(ImageView.ScaleType.FIT_CENTER);
			art.setImageResource(R.drawable.ic_note);
			Ui.tint(art, Ui.DIM);
		}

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

	/** Shows the position, and again every second while playing. */
	private void updatePosition() {
		seekBar.removeCallbacks(tick);
		int position = player.position();
		if (!seeking) {
			seekBar.setProgress(position);
			elapsed.setText(Ui.time(position));
		}
		// Right after the shown second changes
		if (player.isPlaying()) seekBar.postDelayed(tick, 1000 - position % 1000 + 10);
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
		player.seek(bar.getProgress());
	}
}
