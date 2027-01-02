package com.infesto.drain.video;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.net.Uri;
import android.text.Html;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.view.View;
import android.view.accessibility.CaptioningManager;
import android.view.accessibility.CaptioningManager.CaptionStyle;

import com.infesto.drain.player.Player;
import com.infesto.drain.settings.Prefs;
import com.infesto.drain.ui.Ui;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Shows the subtitles of the player's current video, looking as chosen in Android's caption settings. */
public final class SubtitleView extends View {
	/** For the activity's result: the file chosen by the user. */
	public static final int OPEN_FILE = 1;

	/** Of the shorter side of the screen, before the size chosen in the settings; as Android's own. */
	private static final float TEXT_SIZE = 0.0533f;
	private static final float MARGIN = 0.05f;

	/** Not Player.IO: searching a big video would hold up everything else. */
	private static final ExecutorService THREAD = Executors.newSingleThreadExecutor();

	/** A cue on the screen. It keeps its place until it's hidden. */
	private static final class Shown {
		final Subtitles.Cue cue;
		final StaticLayout layout;
		/** The row next to the edge of the screen that it's at, counted from there. */
		int row;

		Shown(Subtitles.Cue cue, StaticLayout layout) {
			this.cue = cue;
			this.layout = layout;
		}

		int end() {
			return row + layout.getLineCount();
		}
	}

	private final Activity activity;
	private final Player player;
	private final CaptioningManager settings;
	private final TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
	private final Runnable update = this::update;
	private CaptionStyle style;
	private Future<?> loading;

	/** The video these are for. */
	private String video;
	private List<Subtitles> choices = new ArrayList<>();
	/** Null for none. */
	private Subtitles chosen;
	private List<Subtitles.Cue> cues = new ArrayList<>();
	private final List<Shown> shown = new ArrayList<>();

	public SubtitleView(Activity activity) {
		super(activity);
		this.activity = activity;
		player = Player.get(activity);
		settings = activity.getSystemService(CaptioningManager.class);
	}

	/** Loads the subtitles again if the video changed, and follows its position while it plays. */
	public void update() {
		removeCallbacks(update);
		String path = player.path();
		if (path != null && !path.equals(video)) load(path);
		if (getWidth() == 0 || style == null) return;

		int position = player.position();
		// First, so that a cue can take the place of one that ends when it starts
		boolean changed = shown.removeIf(old -> position < old.cue.start || position >= old.cue.end);
		long next = Long.MAX_VALUE;
		for (Subtitles.Cue cue : cues) {
			if (cue.start > position) {
				next = Math.min(next, cue.start);
				break;
			}
			if (cue.end <= position) continue;
			next = Math.min(next, cue.end);
			changed |= show(cue);
		}
		if (changed) invalidate();
		// Nothing to do in between, but the player may be a little late
		if (player.isPlaying() && next < Long.MAX_VALUE) postDelayed(update, Math.max(10, Math.min(next - position, 1000)));
	}

	/** Not visible anymore. */
	public void stop() {
		removeCallbacks(update);
	}

	/** Adds a cue in the first free rows, unless it's there already. */
	private boolean show(Subtitles.Cue cue) {
		// Some styled subtitles have the same text several times, as its shadow or outline
		for (Shown other : shown) if (other.cue == cue || other.cue.text.equals(cue.text) && other.cue.top == cue.top) return false;
		CharSequence text = Html.fromHtml(cue.text, Html.FROM_HTML_MODE_COMPACT);
		Shown added = new Shown(cue, StaticLayout.Builder.obtain(text, 0, text.length(), paint, Math.round(getWidth() * (1 - 2 * MARGIN)))
			.setAlignment(Layout.Alignment.ALIGN_CENTER)
			.setIncludePad(false)
			.build());
		for (int i = 0; i < shown.size(); i++) {
			Shown other = shown.get(i);
			if (other.cue.top != cue.top || other.row >= added.end() || added.row >= other.end()) continue;
			// Taken: tries above it, and compares with all others again
			added.row = other.end();
			i = -1;
		}
		shown.add(added);
		return true;
	}

	// --- Look ---

	/** Reads the caption settings, which may have changed while the screen wasn't visible. */
	public void applyStyle() {
		style = settings.getUserStyle();
		paint.setTextSize(Math.min(getWidth(), getHeight()) * TEXT_SIZE * settings.getFontScale());
		paint.setTypeface(style.getTypeface());
		shown.clear();
		update();
		invalidate();
	}

	@Override
	protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
		applyStyle();
	}

	@Override
	protected void onDraw(Canvas canvas) {
		int foreground = style.hasForegroundColor() ? style.foregroundColor : Color.WHITE;
		int background = style.hasBackgroundColor() ? style.backgroundColor : Color.TRANSPARENT;
		int window = style.hasWindowColor() ? style.windowColor : Color.TRANSPARENT;
		int edge = style.hasEdgeType() ? style.edgeType : CaptionStyle.EDGE_TYPE_OUTLINE;
		int edgeColor = style.hasEdgeColor() ? style.edgeColor : Color.BLACK;
		boolean outlined = edge == CaptionStyle.EDGE_TYPE_OUTLINE;
		boolean shadow = edge != CaptionStyle.EDGE_TYPE_NONE && edge != CaptionStyle.EDGE_TYPE_UNSPECIFIED && !outlined;
		float thickness = paint.getTextSize() / 12;
		float margin = getHeight() * MARGIN;
		float padding = paint.getTextSize() / 6;
		int rowHeight = paint.getFontMetricsInt(null);

		for (Shown item : shown) {
			StaticLayout layout = item.layout;
			canvas.save();
			canvas.translate(getWidth() * MARGIN, item.cue.top ? margin + item.row * rowHeight : getHeight() - margin - item.end() * rowHeight);
			paint.setStyle(Paint.Style.FILL);
			float left = getWidth(), right = 0;
			for (int line = 0; line < layout.getLineCount(); line++) {
				left = Math.min(left, layout.getLineLeft(line));
				right = Math.max(right, layout.getLineRight(line));
			}
			paint.setColor(window);
			canvas.drawRect(left - padding, 0, right + padding, layout.getHeight(), paint);
			paint.setColor(background);
			for (int line = 0; line < layout.getLineCount(); line++) {
				canvas.drawRect(layout.getLineLeft(line) - padding, layout.getLineTop(line), layout.getLineRight(line) + padding, layout.getLineBottom(line), paint);
			}
			if (outlined) {
				paint.setStyle(Paint.Style.STROKE);
				paint.setStrokeJoin(Paint.Join.ROUND);
				paint.setStrokeWidth(thickness * 2);
				paint.setColor(edgeColor);
				layout.draw(canvas);
				paint.setStyle(Paint.Style.FILL);
			}
			if (shadow) paint.setShadowLayer(thickness, thickness, thickness, edgeColor);
			paint.setColor(foreground);
			layout.draw(canvas);
			paint.clearShadowLayer();
			canvas.restore();
		}
	}

	// --- Choosing ---

	private void load(String path) {
		video = path;
		choices = new ArrayList<>();
		select(null);
		inBackground(() -> {
			List<Subtitles> found = Subtitles.of(activity, path);
			return () -> {
				choices = found;
				Locale wanted = settings.getLocale();
				if (Prefs.isOn(activity, Prefs.SUBTITLES)) select(Subtitles.best(found, wanted != null ? wanted : Locale.getDefault()));
			};
		});
	}

	private void select(Subtitles subtitles) {
		chosen = subtitles;
		cues = new ArrayList<>();
		shown.clear();
		invalidate();
		if (loading != null) loading.cancel(true);
		if (subtitles == null) return;
		inBackground(() -> {
			List<Subtitles.Cue> read = null;
			try {
				read = subtitles.read(activity);
			} catch (IOException | RuntimeException e) {
				// Reported below
			}
			List<Subtitles.Cue> found = read;
			return () -> {
				if (found == null || found.isEmpty()) Ui.toast(activity, "No subtitles in " + subtitles.label);
				else cues = found;
				update();
			};
		});
	}

	private interface Loading {
		/** Returns what to do with the result on the main thread. */
		Runnable load();
	}

	/** Loads something for the current video, dropping what was being loaded before. */
	private void inBackground(Loading task) {
		if (loading != null) loading.cancel(true);
		Future<?>[] own = new Future<?>[1];
		own[0] = loading = THREAD.submit(() -> {
			Runnable result = task.load();
			activity.runOnUiThread(() -> {
				if (loading == own[0] && !activity.isDestroyed()) result.run();
			});
		});
	}

	/** Lets the user choose the subtitles. */
	public void choose() {
		List<String> labels = new ArrayList<>();
		labels.add("Off");
		for (Subtitles choice : choices) labels.add(choice.label);
		labels.add("Open a file…");
		List<Subtitles> offered = choices;
		new AlertDialog.Builder(activity)
			.setTitle("Subtitles")
			.setSingleChoiceItems(labels.toArray(new String[0]), offered.indexOf(chosen) + 1, (dialog, which) -> {
				dialog.dismiss();
				if (which > offered.size()) {
					activity.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), OPEN_FILE);
					return;
				}
				// Also for the next videos
				Prefs.get(activity).edit().putBoolean(Prefs.SUBTITLES, which > 0).apply();
				select(which == 0 ? null : offered.get(which - 1));
			})
			.show();
	}

	/** Shows a file that the user chose. */
	public void open(Uri uri) {
		Subtitles file = Subtitles.file(uri, "Opened file", "");
		choices.add(file);
		select(file);
	}
}
