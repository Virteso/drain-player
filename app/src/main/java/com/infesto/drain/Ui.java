package com.infesto.drain;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Helpers for building the screens in code with framework views. The look is always dark. */
final class Ui {
	static final int TEXT = 0xFFEAE6EE;
	static final int DIM = 0xFFA5A0AC;
	static final int PANEL = 0xFF26242B;
	private static final int BACKGROUND = 0xFF141218;
	private static final ColorStateList RIPPLE = ColorStateList.valueOf(0x33FFFFFF);

	static final int MATCH = LinearLayout.LayoutParams.MATCH_PARENT;
	static final int WRAP = LinearLayout.LayoutParams.WRAP_CONTENT;

	private Ui() {}

	static int dp(Context context, int value) {
		return Math.round(value * context.getResources().getDisplayMetrics().density);
	}

	/** Sets the padding, in dp. */
	static void pad(View view, int horizontal, int vertical) {
		int x = dp(view.getContext(), horizontal);
		int y = dp(view.getContext(), vertical);
		view.setPadding(x, y, x, y);
	}

	static int accent(Context context) {
		return context.getColor(R.color.accent);
	}

	/** Size in a linear layout (px, MATCH or WRAP), with a share of the space left over. */
	static LinearLayout.LayoutParams size(int width, int height, float weight) {
		return new LinearLayout.LayoutParams(width, height, weight);
	}

	static LinearLayout column(Context context) {
		LinearLayout column = new LinearLayout(context);
		column.setOrientation(LinearLayout.VERTICAL);
		return column;
	}

	static LinearLayout row(Context context) {
		LinearLayout row = new LinearLayout(context);
		row.setGravity(Gravity.CENTER_VERTICAL);
		return row;
	}

	static TextView text(Context context, String value, int sp, int color) {
		TextView text = new TextView(context);
		text.setText(value);
		text.setTextSize(sp);
		text.setTextColor(color);
		return text;
	}

	/** One line, cut at the end when it doesn't fit. */
	static TextView line(Context context, String value, int sp, int color) {
		TextView text = text(context, value, sp, color);
		text.setSingleLine();
		text.setEllipsize(TextUtils.TruncateAt.END);
		return text;
	}

	/** Like 3:45. */
	static String time(long ms) {
		return DateUtils.formatElapsedTime(ms / 1000);
	}

	/** Like "3 songs · 12:30". */
	static String summary(int songs, long duration) {
		return (songs == 1 ? "1 song" : songs + " songs") + (duration > 0 ? " · " + time(duration) : "");
	}

	static void tint(ImageView view, int color) {
		view.setImageTintList(ColorStateList.valueOf(color));
	}

	static ImageButton button(Context context, int icon, String label, int sizeDp, Runnable onClick) {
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

	static void clickable(View view, Runnable onClick) {
		view.setBackground(new RippleDrawable(RIPPLE, null, new ColorDrawable(Color.WHITE)));
		view.setOnClickListener(v -> onClick.run());
	}

	/** Title bar: back, title and buttons. */
	static LinearLayout titleBar(Activity activity, TextView title, Runnable onBack, View... buttons) {
		LinearLayout bar = row(activity);
		pad(bar, 4, 4);
		bar.addView(button(activity, R.drawable.ic_arrow_back, "Back", 48, onBack));
		pad(title, 8, 0);
		bar.addView(title, size(0, WRAP, 1));
		for (View button : buttons) bar.addView(button);
		return bar;
	}

	/** Shows root as the screen's content: edge to edge, kept clear of the system bars. */
	static void show(Activity activity, View root) {
		applyBackground(activity);
		root.setOnApplyWindowInsetsListener((view, insets) -> {
			android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
			view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
			return WindowInsets.CONSUMED;
		});
		activity.setContentView(root);
		// From Android 15 apps are always edge to edge
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) activity.getWindow().setDecorFitsSystemWindows(false);
	}

	static void applyBackground(Activity activity) {
		boolean black = Prefs.isOn(activity, Prefs.BLACK);
		activity.getWindow().setBackgroundDrawable(new ColorDrawable(black ? Color.BLACK : BACKGROUND));
	}
}
