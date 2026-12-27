package com.infesto.drain;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/** All playlists: opening, creating, renaming and deleting them. */
final class PlaylistsPage extends Page {
	private record Playlist(String name, long edited, int size, long duration, List<Song> covers) {}

	private List<Playlist> playlists = new ArrayList<>();

	PlaylistsPage(LibraryActivity screen) {
		super(screen);
	}

	@Override
	void load() {
		screen.withLibrary(library -> screen.inBackground(() -> {
			List<Playlist> found = new ArrayList<>();
			for (String name : Playlists.names(screen)) {
				List<Song> songs = Playlists.read(screen, name, library);
				found.add(new Playlist(name, Playlists.lastEdited(screen, name), songs.size(), Song.duration(songs), Song.first(songs)));
			}
			return found;
		}, found -> {
			playlists = found;
			screen.sort.sort(playlists, Comparator.comparing(Playlist::name, String.CASE_INSENSITIVE_ORDER), Playlist::edited, Playlist::duration);
			List<ListScreen.Row> rows = new ArrayList<>();
			for (Playlist playlist : playlists) {
				rows.add(new ListScreen.Row(R.drawable.ic_playlist, playlist.covers, playlist.name, Ui.summary(playlist.size, playlist.duration), playlist.name, false));
			}
			show(rows, "No playlists yet.\n\nTap + to create one, or choose one in a song's options");
		}));
	}

	@Override
	void onClick(int position) {
		SongsActivity.openPlaylist(screen, playlists.get(position).name);
	}

	@Override
	Map<String, Runnable> menu(int position) {
		String name = playlists.get(position).name;
		Supplier<List<String>> paths = paths(List.of(position));
		Map<String, Runnable> menu = new LinkedHashMap<>();
		menu.put("Play", () -> screen.play(paths));
		menu.putAll(SongMenu.of(screen, paths));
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
		menu.put("Delete", () -> PlaylistDialogs.delete(screen, names, this::load));
	}

	private List<String> names(List<Integer> positions) {
		List<String> names = new ArrayList<>();
		for (int position : positions) names.add(playlists.get(position).name);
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
