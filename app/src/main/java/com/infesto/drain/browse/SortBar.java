package com.infesto.drain.browse;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.widget.ImageButton;

import com.infesto.drain.R;
import com.infesto.drain.media.Song;
import com.infesto.drain.ui.Ui;

import java.util.Comparator;
import java.util.List;
import java.util.function.Function;
import java.util.function.ToLongFunction;

/** The sorting buttons for a title bar. Choosing the same one again reverses the order. */
final class SortBar {
	/** Unsorted: the order the list has by itself, until a button is chosen. */
	static final int NONE = -1;
	static final int NAME = 0;
	static final int CHANGED = 1;
	static final int DURATION = 2;

	private static final int[] ICONS = {R.drawable.ic_sort_name, R.drawable.ic_sort_changed, R.drawable.ic_sort_duration};
	private static final String[] LABELS = {"Sort by name", "Sort by last changed", "Sort by duration"};

	final ImageButton[] buttons = new ImageButton[ICONS.length];
	private final Context context;
	int key;
	boolean reversed;

	SortBar(Context context, int key, boolean reversed, Runnable onChange) {
		this.context = context;
		this.key = key;
		this.reversed = reversed;
		for (int i = 0; i < buttons.length; i++) {
			int chosen = i;
			buttons[i] = Ui.button(context, ICONS[i], LABELS[i], 44, () -> {
				this.reversed = this.key == chosen && !this.reversed;
				this.key = chosen;
				update();
				onChange.run();
			});
			buttons[i].setForegroundGravity(Gravity.BOTTOM | Gravity.END);
			buttons[i].setForegroundTintList(ColorStateList.valueOf(Ui.accent(context)));
		}
		update();
	}

	private void update() {
		for (int i = 0; i < buttons.length; i++) {
			boolean chosen = i == key;
			// Last changed starts with the newest
			boolean ascending = reversed == (key == CHANGED);
			Ui.tint(buttons[i], chosen ? Ui.accent(context) : Ui.DIM);
			buttons[i].setForeground(chosen ? context.getDrawable(ascending ? R.drawable.ic_ascending : R.drawable.ic_descending) : null);
			buttons[i].setContentDescription(!chosen ? LABELS[i] : LABELS[i] + (ascending ? ", ascending" : ", descending"));
		}
	}

	/** Sorts items as chosen, those that are otherwise equal by name. */
	<T> void sort(List<T> items, Function<T, String> name, ToLongFunction<T> changed, ToLongFunction<T> duration) {
		if (key == NONE) return;
		Comparator<T> byName = Comparator.comparing(name, String.CASE_INSENSITIVE_ORDER);
		Comparator<T> order = key == NAME ? byName
			: key == CHANGED ? Comparator.comparingLong(changed).reversed().thenComparing(byName)
			: Comparator.comparingLong(duration).thenComparing(byName);
		items.sort(reversed ? order.reversed() : order);
	}

	void sort(List<Song> songs) {
		sort(songs, song -> song.title, song -> song.changed, song -> song.duration);
	}
}
