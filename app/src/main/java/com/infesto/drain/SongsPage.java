package com.infesto.drain;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/** All songs. */
final class SongsPage extends Page {
	private List<Song> songs = new ArrayList<>();

	SongsPage(LibraryActivity screen) {
		super(screen);
	}

	@Override
	void load() {
		screen.withLibrary(library -> {
			songs = new ArrayList<>(library.songs);
			screen.sort.sort(songs);
			showRows(ListScreen.Row.of(songs), "No music on this device");
		});
	}

	@Override
	void onClick(int position) {
		screen.play(songs.get(position).path);
	}

	@Override
	Map<String, Runnable> menu(int position) {
		return SongMenu.of(screen, songs.get(position));
	}

	@Override
	Supplier<List<String>> paths(List<Integer> positions) {
		List<String> paths = Song.pathsAt(songs, positions);
		return () -> paths;
	}

	@Override
	void onAction() {
		List<String> paths = Song.paths(songs);
		screen.play(() -> paths);
	}
}
