package com.infesto.drain.browse;

import com.infesto.drain.R;
import com.infesto.drain.ui.ListScreen;

import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/** What one tab of the library shows and does. */
abstract class Page {
	final LibraryActivity screen;

	Page(LibraryActivity screen) {
		this.screen = screen;
	}

	/** The access it needs: any one of these. */
	String[] permissions() {
		return ListScreen.EITHER;
	}

	/** Loads what's shown and passes it to show, sorted by the screen's sort bar. */
	abstract void load();

	abstract void onClick(int position);

	// As in ListScreen

	abstract Map<String, Runnable> menu(int position);

	abstract Supplier<List<String>> paths(List<Integer> positions);

	void editSelectionMenu(Map<String, Runnable> menu, List<Integer> positions) {}

	// The button at the end of the title bar

	int actionIcon() {
		return R.drawable.ic_play;
	}

	String actionLabel() {
		return "Play all";
	}

	/** Whether the screen's sort bar applies. */
	boolean isSortable() {
		return true;
	}

	/** Whether the screen's button to show hidden files applies. */
	boolean canHide() {
		return false;
	}

	boolean hasAction() {
		return true;
	}

	abstract void onAction();

	String title() {
		return "Library";
	}

	/** Whether back stays in this page. */
	boolean canGoBack() {
		return false;
	}

	void goBack() {}

	/** Whether this is the page on the screen: something loaded for another one isn't shown anymore. */
	boolean isShown() {
		return screen.page() == this;
	}

	void showRows(List<ListScreen.Row> rows, String emptyText) {
		if (isShown()) screen.show(rows, emptyText);
	}
}
