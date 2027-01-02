package com.infesto.drain.browse;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;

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
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The songs of one group of the library (a folder of songs or videos, artist, album or genre), or of a playlist, which can be edited here. */
public final class SongsActivity extends ListScreen {
	private static final String KIND = "kind";
	private static final String KEY = "key";
	private static final String NAME = "name";

	private int kind;
	/** The group's key, or the playlist's name. */
	private String key;
	private SortBar sort;

	/** Shows the group of a kind that has the song. */
	public static void open(Activity from, int kind, Song song) {
		open(from, kind, Group.key(song, kind), Group.name(song, kind));
	}

	static void openPlaylist(Activity from, String name) {
		open(from, Group.PLAYLIST, name, name);
	}

	private static void open(Activity from, int kind, String key, String name) {
		from.startActivity(new Intent(from, SongsActivity.class).putExtra(KIND, kind).putExtra(KEY, key).putExtra(NAME, name));
	}

	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);
		kind = getIntent().getIntExtra(KIND, Group.PLAYLIST);
		key = getIntent().getStringExtra(KEY);
		sort = new SortBar(this, SortBar.NONE, false, this::load);
		String name = getIntent().getStringExtra(NAME);
		View play = Ui.button(this, R.drawable.ic_play, "Play all", 48, () -> {
			List<String> paths = Song.paths(songs);
			play(() -> paths);
		});
		// A playlist has its own order
		if (kind == Group.PLAYLIST) {
			build(name, null, Ui.button(this, R.drawable.ic_delete, "Delete playlist", 48,
				() -> PlaylistDialogs.delete(this, List.of(key), this::finish)), play);
		}
		else build(name, null, sort.buttons[0], sort.buttons[1], sort.buttons[2], play);
	}

	@Override
	public void load() {
		Ui.inBackground(this, () -> {
			Library library = new Library(this);
			return kind == Group.PLAYLIST ? Playlists.read(this, key, library) : Group.songs(library, kind, key);
		}, found -> {
			sort.sort(found);
			show(found);
		});
	}

	private void show(List<Song> newSongs) {
		songs = newSongs;
		show(Row.of(songs), kind == Group.PLAYLIST ? "This playlist is empty.\n\nChoose it in the options of a song, video or folder to add it" : "Nothing to play here");
	}

	@Override
	protected void onClick(int position) {
		play(songs.get(position).path);
	}

	@Override
	protected Map<String, Runnable> menu(int position) {
		Song song = songs.get(position);
		Map<String, Runnable> menu = new LinkedHashMap<>();
		if (kind == Group.PLAYLIST) {
			menu.put("Move up", () -> move(song, -1));
			menu.put("Move down", () -> move(song, 1));
			menu.put("Remove from playlist", () -> remove(Set.of(song.path)));
		}
		menu.putAll(SongMenu.of(this, song));
		return menu;
	}

	@Override
	protected void editSelectionMenu(Map<String, Runnable> menu, List<Integer> positions) {
		if (kind != Group.PLAYLIST) return;
		List<String> paths = Song.pathsAt(songs, positions);
		menu.put("Remove from playlist", () -> remove(new HashSet<>(paths)));
	}

	// --- Editing the playlist. By path, as it may have been loaded again since a menu opened ---

	private void move(Song song, int by) {
		ArrayList<Song> edited = new ArrayList<>(songs);
		int position = Song.paths(edited).indexOf(song.path);
		int target = position + by;
		if (position < 0 || target < 0 || target >= edited.size()) return;
		Collections.swap(edited, position, target);
		save(edited);
	}

	private void remove(Set<String> paths) {
		ArrayList<Song> edited = new ArrayList<>(songs);
		edited.removeIf(song -> paths.contains(song.path));
		save(edited);
	}

	private void save(List<Song> edited) {
		show(edited);
		Player.IO.execute(() -> PlaylistDialogs.saved(this, key, Playlists.write(this, key, edited)));
	}
}
