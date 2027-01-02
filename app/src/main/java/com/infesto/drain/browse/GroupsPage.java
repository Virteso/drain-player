package com.infesto.drain.browse;

import com.infesto.drain.media.Group;
import com.infesto.drain.media.Song;
import com.infesto.drain.ui.ListScreen;
import com.infesto.drain.ui.SongMenu;
import com.infesto.drain.ui.Ui;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/** The songs grouped by folder, artist, album or genre, or the videos by folder. */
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
	String[] permissions() {
		return new String[] {kind == Group.VIDEO_FOLDER ? ListScreen.VIDEO : ListScreen.AUDIO};
	}

	@Override
	void load() {
		screen.withLibrary(library -> {
			show(Group.all(library, kind), kind == Group.VIDEO_FOLDER ? "No videos on this device" : "No music on this device");
		});
	}

	/** Shows these groups, sorted. */
	void show(List<Group> found, String emptyText) {
		groups = found;
		screen.sort.sort(groups, group -> group.name, group -> group.changed, group -> group.duration);
		List<ListScreen.Row> rows = new ArrayList<>();
		for (Group group : groups) {
			String summary = Ui.summary(group.songs, group.duration);
			rows.add(new ListScreen.Row(icon, Group.isFolder(kind) || kind == Group.GENRE ? List.of() : Song.first(group.songs),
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
