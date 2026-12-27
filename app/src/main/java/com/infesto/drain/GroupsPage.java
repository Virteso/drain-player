package com.infesto.drain;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/** The songs grouped by folder, artist, album or genre. */
final class GroupsPage extends Page {
	private final int kind;
	private final int icon;
	private List<Group> groups = new ArrayList<>();

	GroupsPage(LibraryActivity screen, int kind, int icon) {
		super(screen);
		this.kind = kind;
		this.icon = icon;
	}

	@Override
	void load() {
		screen.withLibrary(library -> {
			groups = Group.all(library.songs, kind);
			screen.sort.sort(groups, Comparator.comparing(group -> group.name, String.CASE_INSENSITIVE_ORDER), group -> group.changed, group -> group.duration);
			List<ListScreen.Row> rows = new ArrayList<>();
			for (Group group : groups) {
				String summary = Ui.summary(group.songs.size(), group.duration);
				boolean isAlbum = kind == Group.ALBUM;
				rows.add(new ListScreen.Row(icon, isAlbum || kind == Group.ARTIST ? Song.first(group.songs) : List.of(),
					group.name, isAlbum ? group.songs.get(0).artist + " · " + summary : summary, group.key, false));
			}
			show(rows, "No music on this device");
		});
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
