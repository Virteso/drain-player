package com.infesto.drain;

import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** The media library: tabs for all songs, their folders, artists, albums and genres, the playlists and the files. */
public final class LibraryActivity extends ListScreen {
	private static final String[] TABS = {"All", "Folders", "Artists", "Albums", "Genres", "Playlists", "Files"};

	private Page[] pages;
	private final TextView[] tabs = new TextView[TABS.length];
	private HorizontalScrollView tabScroll;
	private int tab;
	private ImageButton action;
	/** Null until loaded; loaded again whenever the screen appears. */
	private Library library;
	SortBar sort;

	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);
		SharedPreferences prefs = Prefs.get(this);
		pages = new Page[] {
			new SongsPage(this),
			new GroupsPage(this, Group.FOLDER, R.drawable.ic_folder),
			new GroupsPage(this, Group.ARTIST, R.drawable.ic_person),
			new GroupsPage(this, Group.ALBUM, R.drawable.ic_album),
			new GroupsPage(this, Group.GENRE, R.drawable.ic_library),
			new PlaylistsPage(this),
			new FilesPage(this)
		};
		tab = Math.min(prefs.getInt(Prefs.TAB, 0), pages.length - 1);
		sort = new SortBar(this, prefs.getInt(Prefs.SORT, SortBar.NAME), prefs.getBoolean(Prefs.SORT_REVERSED, false), () -> {
			prefs.edit().putInt(Prefs.SORT, sort.key).putBoolean(Prefs.SORT_REVERSED, sort.reversed).apply();
			showPage();
		});
		action = Ui.button(this, R.drawable.ic_play, "", 48, () -> page().onAction());

		LinearLayout bar = Ui.row(this);
		for (int i = 0; i < TABS.length; i++) {
			int index = i;
			TextView view = Ui.line(this, TABS[i], 15, Ui.DIM);
			Ui.clickable(view, () -> {
				tab = index;
				prefs.edit().putInt(Prefs.TAB, index).apply();
				showPage();
			});
			Ui.pad(view, 10, 14);
			bar.addView(view);
			tabs[i] = view;
		}
		tabScroll = new HorizontalScrollView(this);
		tabScroll.setHorizontalScrollBarEnabled(false);
		tabScroll.addView(bar);
		build("Library", tabScroll, sort.buttons[0], sort.buttons[1], sort.buttons[2], action);
	}

	Page page() {
		return pages[tab];
	}

	/** Shows the current page from its top, after it or its order changed. */
	void showPage() {
		// Its rows may take a moment to load, and the old ones aren't its own
		show(new ArrayList<>(), "");
		list.setSelection(0);
		loadPage();
	}

	private void loadPage() {
		for (int i = 0; i < tabs.length; i++) {
			tabs[i].setTextColor(i == tab ? Ui.accent(this) : Ui.DIM);
			tabs[i].setSelected(i == tab);
		}
		// Posted, as at first the tabs aren't laid out yet
		tabScroll.post(() -> tabScroll.smoothScrollTo(tabs[tab].getLeft() - (tabScroll.getWidth() - tabs[tab].getWidth()) / 2, 0));
		Page page = page();
		setHeading(page.title());
		action.setImageResource(page.actionIcon());
		action.setContentDescription(page.actionLabel());
		action.setVisibility(page.hasAction() ? View.VISIBLE : View.INVISIBLE);
		if (isAllowed()) page.load();
		else refresh();
	}

	@Override
	void load() {
		library = null;
		loadPage();
	}

	/** Passes on the library, loading it first if needed. */
	void withLibrary(Consumer<Library> use) {
		if (library != null) {
			use.accept(library);
			return;
		}
		Ui.inBackground(this, () -> new Library(this), loaded -> {
			library = loaded;
			use.accept(loaded);
		});
	}

	@Override
	void onClick(int position) {
		page().onClick(position);
	}

	@Override
	Map<String, Runnable> menu(int position) {
		return page().menu(position);
	}

	@Override
	Supplier<List<String>> paths(List<Integer> positions) {
		return page().paths(positions);
	}

	@Override
	void editSelectionMenu(Map<String, Runnable> menu, List<Integer> positions) {
		page().editSelectionMenu(menu, positions);
	}

	@Override
	boolean canGoBack() {
		return page().canGoBack();
	}

	@Override
	void goBack() {
		page().goBack();
	}
}
