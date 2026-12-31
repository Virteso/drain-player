package com.infesto.drain;

import android.os.Environment;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Songs of the library that belong together: those in one folder, by one artist, in one playlist, ... */
final class Group {
	// What songs are grouped by
	/** Not in the library: see Playlists. */
	static final int PLAYLIST = 0;
	static final int FOLDER = 1;
	static final int ARTIST = 2;
	static final int GENRE = 3;
	static final int ALBUM = 4;

	/** Identifies the group among those of its kind. */
	final String key;
	final String name;
	final List<Song> songs = new ArrayList<>();
	/** When the last changed song was. */
	long changed;
	long duration;

	Group(String key, String name) {
		this.key = key;
		this.name = name;
	}

	/** Which group of a kind the song is in. */
	static String key(Song song, int kind) {
		return switch (kind) {
			case FOLDER -> song.path.substring(0, song.path.lastIndexOf('/'));
			case ARTIST -> song.artist;
			case GENRE -> song.genre;
			// Different albums can have the same name
			default -> Long.toString(song.albumId);
		};
	}

	/** How the song's group of a kind is shown. */
	static String name(Song song, int kind) {
		if (kind == ALBUM) return song.album.isEmpty() ? "Unknown album" : song.album;
		String key = key(song, kind);
		if (kind != FOLDER) return key;
		return key.equals(Environment.getExternalStorageDirectory().getPath()) ? "Internal storage" : key.substring(key.lastIndexOf('/') + 1);
	}

	static List<Group> all(List<Song> songs, int kind) {
		Map<String, Group> groups = new LinkedHashMap<>();
		for (Song song : songs) {
			Group group = groups.computeIfAbsent(key(song, kind), key -> new Group(key, name(song, kind)));
			group.songs.add(song);
			group.changed = Math.max(group.changed, song.changed);
			group.duration += song.duration;
		}
		for (Group group : groups.values()) order(group.songs, kind);
		return new ArrayList<>(groups.values());
	}

	/** The songs of one group. */
	static List<Song> songs(List<Song> songs, int kind, String key) {
		ArrayList<Song> found = new ArrayList<>();
		for (Song song : songs) if (key(song, kind).equals(key)) found.add(song);
		order(found, kind);
		return found;
	}

	/** A folder's songs go by file name, others in album order. */
	private static void order(List<Song> songs, int kind) {
		songs.sort(kind == FOLDER ? Comparator.comparing(song -> song.path, String.CASE_INSENSITIVE_ORDER)
			: kind == ALBUM ? Comparator.comparingInt(song -> song.track) : Song.BY_ALBUM);
	}
}
