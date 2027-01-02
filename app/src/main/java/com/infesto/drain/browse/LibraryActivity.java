package com.infesto.drain.browse;

import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.infesto.drain.R;
import com.infesto.drain.media.Group;
import com.infesto.drain.media.Library;
import com.infesto.drain.settings.Prefs;
import com.infesto.drain.settings.SettingsActivity;
import com.infesto.drain.ui.ListScreen;
import com.infesto.drain.ui.Ui;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The main screen, the media library: tabs for the folders of music and of videos, the watched videos, the
 * artists, albums and genres of the music, the playlists and the files.
 */
public final class LibraryActivity extends ListScreen {
	private static final String[] TABS = {"Music", "Videos", "History", "Artists", "Albums", "Genres", "Playlists", "Files"};

	private Page[] pages;
	private final TextView[] tabs = new TextView[TABS.length];
	private HorizontalScrollView tabScroll;
	private int tab;
	private ImageButton hidden;
	private ImageButton action;
	/** Null until loaded; loaded again whenever the screen appears. */
	private Library library;
	SortBar sort;

	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);
		SharedPreferences prefs = Prefs.get(this);
		pages = new Page[] {
			new GroupsPage(this, Group.FOLDER, R.drawable.ic_folder),
			new GroupsPage(this, Group.VIDEO_FOLDER, R.drawable.ic_folder),
			new HistoryPage(this),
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
		hidden = Ui.button(this, R.drawable.ic_visible, "", 44, () -> {
			prefs.edit().putBoolean(Prefs.HIDE, !Prefs.isOn(this, Prefs.HIDE)).apply();
			showPage();
			askForHidden(this);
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
		LinearLayout header = Ui.row(this);
		Ui.fill(header, tabScroll);
		header.addView(Ui.button(this, R.drawable.ic_settings, "Settings", 48, () -> startActivity(new Intent(this, SettingsActivity.class))));
		build("Library", header, hidden, sort.buttons[0], sort.buttons[1], sort.buttons[2], action);
		if (state == null && !(isAllowed(AUDIO) && isAllowed(VIDEO))) requestPermissions(EITHER, 0);
	}

	@Override
	protected String[] permissions() {
		return page().permissions();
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
		for (View button : sort.buttons) button.setVisibility(page.isSortable() ? View.VISIBLE : View.GONE);
		boolean hides = Prefs.isOn(this, Prefs.HIDE);
		hidden.setVisibility(page.canHide() ? View.VISIBLE : View.GONE);
		hidden.setContentDescription(hides ? "Show hidden files" : "Hide hidden files");
		Ui.tint(hidden, hides ? Ui.DIM : Ui.accent(this));
		action.setImageResource(page.actionIcon());
		action.setContentDescription(page.actionLabel());
		action.setVisibility(page.hasAction() ? View.VISIBLE : View.INVISIBLE);
		if (isAllowed()) page.load();
		else refresh();
	}

	@Override
	public void load() {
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
	protected void onClick(int position) {
		page().onClick(position);
	}

	@Override
	protected Map<String, Runnable> menu(int position) {
		return page().menu(position);
	}

	@Override
	protected Supplier<List<String>> paths(List<Integer> positions) {
		return page().paths(positions);
	}

	@Override
	protected void editSelectionMenu(Map<String, Runnable> menu, List<Integer> positions) {
		page().editSelectionMenu(menu, positions);
	}

	@Override
	protected boolean canGoBack() {
		return page().canGoBack();
	}

	@Override
	protected void goBack() {
		page().goBack();
	}
}
