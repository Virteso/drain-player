package com.infesto.drain.browse;

import com.infesto.drain.R;
import com.infesto.drain.media.Group;
import com.infesto.drain.media.Library;
import com.infesto.drain.media.Song;
import com.infesto.drain.player.Player;
import com.infesto.drain.playlists.PlaylistDialogs;
import com.infesto.drain.playlists.Playlists;
import com.infesto.drain.ui.ListScreen;
import com.infesto.drain.ui.SongMenu;
import com.infesto.drain.ui.Ui;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/** All playlists: opening, creating, renaming and deleting them. */
final class PlaylistsPage extends GroupsPage {

	PlaylistsPage(LibraryActivity screen) {
		super(screen, Group.PLAYLIST, R.drawable.ic_playlist);
	}

	@Override
	String[] permissions() {
		return ListScreen.EITHER;
	}

	@Override
	void load() {
		screen.withLibrary(library -> Ui.inBackground(screen, () -> {
			List<Group> found = new ArrayList<>();
			for (String name : Playlists.names(screen)) {
				Group playlist = new Group(name, name);
				playlist.songs.addAll(Playlists.read(screen, name, library));
				playlist.changed = Playlists.lastEdited(screen, name);
				for (Song song : playlist.songs) playlist.duration += song.duration;
				found.add(playlist);
			}
			return found;
		}, found -> show(found, "No playlists yet.\n\nTap + to create one, or choose one in a song's options")));
	}

	@Override
	void onClick(int position) {
		SongsActivity.openPlaylist(screen, groups.get(position).name);
	}

	@Override
	Map<String, Runnable> menu(int position) {
		String name = groups.get(position).name;
		Supplier<List<String>> paths = paths(List.of(position));
		Map<String, Runnable> menu = new LinkedHashMap<>();
		menu.put("Play", () -> screen.play(paths));
		menu.putAll(SongMenu.of(screen, paths));
		menu.remove(SongMenu.DELETE);
		menu.put("Rename", () -> PlaylistDialogs.name(screen, "Rename playlist", name, renamed -> {
			if (!renamed.equals(name) && PlaylistDialogs.isFree(screen, renamed)) {
				// On the IO thread, after any change still being saved
				Player.IO.execute(() -> Playlists.rename(screen, name, renamed));
				load();
			}
		}));
		menu.put("Delete", () -> PlaylistDialogs.delete(screen, List.of(name), this::load));
		return menu;
	}

	@Override
	Supplier<List<String>> paths(List<Integer> positions) {
		List<String> names = names(positions);
		return () -> {
			Library library = new Library(screen);
			List<String> paths = new ArrayList<>();
			for (String name : names) paths.addAll(Song.paths(Playlists.read(screen, name, library)));
			return paths;
		};
	}

	@Override
	void editSelectionMenu(Map<String, Runnable> menu, List<Integer> positions) {
		List<String> names = names(positions);
		menu.remove(SongMenu.DELETE);
		menu.put("Delete", () -> PlaylistDialogs.delete(screen, names, this::load));
	}

	private List<String> names(List<Integer> positions) {
		List<String> names = new ArrayList<>();
		for (int position : positions) names.add(groups.get(position).name);
		return names;
	}

	@Override
	int actionIcon() {
		return R.drawable.ic_add;
	}

	@Override
	String actionLabel() {
		return "New playlist";
	}

	@Override
	void onAction() {
		PlaylistDialogs.create(screen, List::of);
	}
}
