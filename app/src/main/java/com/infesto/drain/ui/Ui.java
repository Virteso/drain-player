package com.infesto.drain.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.text.InputFilter;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.infesto.drain.R;
import com.infesto.drain.media.Song;
import com.infesto.drain.player.Player;
import com.infesto.drain.settings.Prefs;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Helpers for building the screens in code with framework views. The look is always dark. */
public final class Ui {
	public static final int TEXT = 0xFFEAE6EE;
	public static final int DIM = 0xFFA5A0AC;
	public static final int PANEL = 0xFF26242B;
	private static final int BACKGROUND = 0xFF141218;
	private static final ColorStateList RIPPLE = ColorStateList.valueOf(0x33FFFFFF);

	public static final int MATCH = LinearLayout.LayoutParams.MATCH_PARENT;
	public static final int WRAP = LinearLayout.LayoutParams.WRAP_CONTENT;

	private Ui() {}

	public static int dp(Context context, int value) {
		return Math.round(value * context.getResources().getDisplayMetrics().density);
	}

	/** Sets the padding, in dp. */
	public static void pad(View view, int horizontal, int vertical) {
		pad(view, horizontal, vertical, horizontal, vertical);
	}

	public static void pad(View view, int left, int top, int right, int bottom) {
		float density = view.getResources().getDisplayMetrics().density;
		view.setPadding(Math.round(left * density), Math.round(top * density), Math.round(right * density), Math.round(bottom * density));
	}

	public static int accent(Context context) {
		return context.getColor(R.color.accent);
	}

	/** Size in a linear layout (px, MATCH or WRAP), with a share of the space left over. */
	public static LinearLayout.LayoutParams size(int width, int height, float weight) {
		return new LinearLayout.LayoutParams(width, height, weight);
	}

	/** Adds a view to a row or column, where it takes the space left over. */
	public static void fill(LinearLayout parent, View view) {
		boolean row = parent.getOrientation() == LinearLayout.HORIZONTAL;
		parent.addView(view, size(row ? 0 : MATCH, row ? WRAP : 0, 1));
	}

	public static LinearLayout column(Context context) {
		LinearLayout column = new LinearLayout(context);
		column.setOrientation(LinearLayout.VERTICAL);
		return column;
	}

	public static LinearLayout row(Context context) {
		LinearLayout row = new LinearLayout(context);
		row.setGravity(Gravity.CENTER_VERTICAL);
		return row;
	}

	public static TextView text(Context context, String value, int sp, int color) {
		TextView text = new TextView(context);
		text.setText(value);
		text.setTextSize(sp);
		text.setTextColor(color);
		return text;
	}

	/** One line, cut at the end when it doesn't fit. */
	public static TextView line(Context context, String value, int sp, int color) {
		TextView text = text(context, value, sp, color);
		text.setSingleLine();
		text.setEllipsize(TextUtils.TruncateAt.END);
		return text;
	}

	/** Like 3:45. */
	public static String time(long ms) {
		return DateUtils.formatElapsedTime(ms / 1000);
	}

	/** Like "3 songs · 12:30". */
	public static String summary(List<Song> songs, long duration) {
		int count = songs.size(), videos = 0;
		for (Song song : songs) if (song.isVideo) videos++;
		String noun = videos == 0 ? "song" : videos == count ? "video" : "file";
		return count + " " + noun + (count == 1 ? "" : "s") + (duration > 0 ? " · " + time(duration) : "");
	}

	public static void tint(ImageView view, int color) {
		view.setImageTintList(ColorStateList.valueOf(color));
	}

	/** Shows the image over the whole view, or if it's null the tinted icon with this padding (dp) around it. */
	public static void picture(ImageView view, Bitmap image, int icon, int tint, int padding) {
		boolean none = image == null;
		if (none) view.setImageResource(icon);
		else view.setImageBitmap(image);
		view.setImageTintList(none ? ColorStateList.valueOf(tint) : null);
		view.setScaleType(none ? ImageView.ScaleType.FIT_CENTER : ImageView.ScaleType.CENTER_CROP);
		pad(view, none ? padding : 0, none ? padding : 0);
	}

	/** Clips the view to round corners (dp), over a color. */
	public static void round(View view, int radius, int color) {
		GradientDrawable shape = new GradientDrawable();
		shape.setColor(color);
		shape.setCornerRadius(dp(view.getContext(), radius));
		view.setBackground(shape);
		view.setClipToOutline(true);
	}

	public static ImageButton button(Context context, int icon, String label, int sizeDp, Runnable onClick) {
		ImageButton button = new ImageButton(context);
		button.setImageResource(icon);
		button.setScaleType(ImageView.ScaleType.FIT_CENTER);
		button.setContentDescription(label);
		button.setBackground(new RippleDrawable(RIPPLE, null, null));
		tint(button, TEXT);
		pad(button, sizeDp / 4, sizeDp / 4);
		int size = dp(context, sizeDp);
		button.setLayoutParams(size(size, size, 0));
		button.setOnClickListener(view -> onClick.run());
		return button;
	}

	public static void clickable(View view, Runnable onClick) {
		view.setBackground(new RippleDrawable(RIPPLE, null, new ColorDrawable(Color.WHITE)));
		view.setOnClickListener(v -> onClick.run());
	}

	public static void toast(Context context, String text) {
		Toast.makeText(context, text, Toast.LENGTH_SHORT).show();
	}

	/** Asks before doing something. */
	public static void confirm(Activity activity, String question, String action, Runnable onConfirm) {
		new AlertDialog.Builder(activity)
			.setMessage(question)
			.setNegativeButton("Cancel", null)
			.setPositiveButton(action, (dialog, which) -> onConfirm.run())
			.show();
	}

	/** Asks for a text, given to onText. The type is one of InputType. */
	public static void ask(Activity activity, String title, String hint, String current, int type, int maxLength, Consumer<String> onText) {
		EditText input = new EditText(activity);
		input.setSingleLine();
		input.setInputType(type);
		input.setFilters(new InputFilter[] {new InputFilter.LengthFilter(maxLength)});
		input.setHint(hint);
		input.setText(current);
		input.selectAll();
		FrameLayout frame = new FrameLayout(activity);
		pad(frame, 20, 8);
		frame.addView(input);
		AlertDialog dialog = new AlertDialog.Builder(activity)
			.setTitle(title)
			.setView(frame)
			.setNegativeButton("Cancel", null)
			.setPositiveButton("OK", (d, which) -> onText.accept(input.getText().toString()))
			.create();
		dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
		dialog.show();
		input.requestFocus();
	}

	/** Shows what a play button does now. */
	public static void playButton(ImageButton button, boolean playing) {
		button.setImageResource(playing ? R.drawable.ic_pause : R.drawable.ic_play);
		button.setContentDescription(playing ? "Pause" : "Play");
	}

	/** Runs loading on the IO thread, then showing with its result on the main thread, unless the screen is gone. */
	public static <T> void inBackground(Activity activity, Supplier<T> loading, Consumer<T> showing) {
		Player.IO.execute(() -> {
			T result = loading.get();
			activity.runOnUiThread(() -> {
				if (!activity.isFinishing() && !activity.isDestroyed()) showing.accept(result);
			});
		});
	}

	/** Title bar: back (the first child), title and buttons. */
	public static LinearLayout titleBar(Activity activity, TextView title, Runnable onBack, View... buttons) {
		LinearLayout bar = row(activity);
		pad(bar, 4, 4);
		bar.addView(button(activity, R.drawable.ic_arrow_back, "Back", 48, onBack));
		pad(title, 8, 0);
		fill(bar, title);
		for (View button : buttons) bar.addView(button);
		return bar;
	}

	/** Shows root as the screen's content: edge to edge, kept clear of the system bars. */
	public static void show(Activity activity, View root) {
		show(activity, root, root);
	}

	/** Like show, but only keeps the inner view clear of the system bars. */
	public static void show(Activity activity, View root, View inner) {
		applyBackground(activity);
		root.setOnApplyWindowInsetsListener((view, insets) -> {
			android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
			inner.setPadding(bars.left, bars.top, bars.right, bars.bottom);
			return WindowInsets.CONSUMED;
		});
		activity.setContentView(root);
		// From Android 15 apps are always edge to edge
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) activity.getWindow().setDecorFitsSystemWindows(false);
	}

	public static void applyBackground(Activity activity) {
		boolean black = Prefs.isOn(activity, Prefs.BLACK);
		activity.getWindow().setBackgroundDrawable(new ColorDrawable(black ? Color.BLACK : BACKGROUND));
	}
}
