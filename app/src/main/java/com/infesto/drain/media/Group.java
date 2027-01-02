package com.infesto.drain.media;

import android.os.Environment;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Songs or videos of the library that belong together: those in one folder, by one artist, in one playlist, ... */
public final class Group {
	// What songs are grouped by
	/** Not in the library: see Playlists. */
	public static final int PLAYLIST = 0;
	public static final int FOLDER = 1;
	public static final int ARTIST = 2;
	public static final int GENRE = 3;
	public static final int ALBUM = 4;
	/** Of videos; the other kinds only have songs. */
	public static final int VIDEO_FOLDER = 5;

	/** Identifies the group among those of its kind. */
	public final String key;
	public final String name;
	public final List<Song> songs = new ArrayList<>();
	/** When the last changed song was. */
	public long changed;
	public long duration;

	public Group(String key, String name) {
		this.key = key;
		this.name = name;
	}

	/** Which group of a kind the song is in. */
	public static String key(Song song, int kind) {
		return switch (kind) {
			case FOLDER, VIDEO_FOLDER -> song.path.substring(0, song.path.lastIndexOf('/'));
			case ARTIST -> song.artist;
			case GENRE -> song.genre;
			// Different albums can have the same name
			default -> Long.toString(song.albumId);
		};
	}

	/** How the song's group of a kind is shown. */
	public static String name(Song song, int kind) {
		if (kind == ALBUM) return song.album.isEmpty() ? "Unknown album" : song.album;
		String key = key(song, kind);
		if (!isFolder(kind)) return key;
		return key.equals(Environment.getExternalStorageDirectory().getPath()) ? "Internal storage" : key.substring(key.lastIndexOf('/') + 1);
	}

	public static boolean isFolder(int kind) {
		return kind == FOLDER || kind == VIDEO_FOLDER;
	}

	/** What the groups of a kind consist of. */
	private static List<Song> members(Library library, int kind) {
		return kind == VIDEO_FOLDER ? library.videos : library.songs;
	}

	public static List<Group> all(Library library, int kind) {
		Map<String, Group> groups = new LinkedHashMap<>();
		for (Song song : members(library, kind)) {
			Group group = groups.computeIfAbsent(key(song, kind), key -> new Group(key, name(song, kind)));
			group.songs.add(song);
			group.changed = Math.max(group.changed, song.changed);
			group.duration += song.duration;
		}
		for (Group group : groups.values()) order(group.songs, kind);
		return new ArrayList<>(groups.values());
	}

	/** The songs of one group. */
	public static List<Song> songs(Library library, int kind, String key) {
		ArrayList<Song> found = new ArrayList<>();
		for (Song song : members(library, kind)) if (key(song, kind).equals(key)) found.add(song);
		order(found, kind);
		return found;
	}

	/** A folder's files go by file name, others in album order. */
	private static void order(List<Song> songs, int kind) {
		songs.sort(isFolder(kind) ? Comparator.comparing(song -> song.path, String.CASE_INSENSITIVE_ORDER)
			: kind == ALBUM ? Comparator.comparingInt(song -> song.track) : Song.BY_ALBUM);
	}
}
