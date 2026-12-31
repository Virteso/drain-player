package com.infesto.drain;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/** The songs grouped by folder, artist, album or genre. */
class GroupsPage extends Page {
	private final int kind;
	private final int icon;
	List<Group> groups = new ArrayList<>();

	GroupsPage(LibraryActivity screen, int kind, int icon) {
		super(screen);
		this.kind = kind;
		this.icon = icon;
	}

	@Override
	void load() {
		screen.withLibrary(library -> {
			show(Group.all(library.songs, kind), "No music on this device");
		});
	}

	/** Shows these groups, sorted. */
	void show(List<Group> found, String emptyText) {
		groups = found;
		screen.sort.sort(groups, group -> group.name, group -> group.changed, group -> group.duration);
		List<ListScreen.Row> rows = new ArrayList<>();
		for (Group group : groups) {
			String summary = Ui.summary(group.songs.size(), group.duration);
			rows.add(new ListScreen.Row(icon, kind == Group.FOLDER || kind == Group.GENRE ? List.of() : Song.first(group.songs),
				group.name, kind == Group.ALBUM ? group.songs.get(0).artist + " · " + summary : summary, group.key, false));
		}
		showRows(rows, emptyText);
	}

	@Override
	void onClick(int position) {
		SongsActivity.open(screen, kind, groups.get(position).songs.get(0));
	}

	@Override
	Map<String, Runnable> menu(int position) {
		return SongMenu.of(screen, paths(List.of(position)));
	}

	@Override
	Supplier<List<String>> paths(List<Integer> positions) {
		List<String> paths = new ArrayList<>();
		for (int position : positions) paths.addAll(Song.paths(groups.get(position).songs));
		return () -> paths;
	}

	/** Plays all groups, in the shown order. */
	@Override
	void onAction() {
		List<String> paths = new ArrayList<>();
		for (Group group : groups) paths.addAll(Song.paths(group.songs));
		screen.play(() -> paths);
	}
}
