package com.infesto.drain.media;

import android.content.Context;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Finds songs and videos in the system's media library, also after their files were moved or renamed. */
public final class Library {
	final List<Song> songs;
	final List<Song> videos;
	private final Map<Long, Song> byId = new HashMap<>();
	private final Map<String, Song> byPath = new HashMap<>();
	private final Map<Long, List<Song>> bySize = new HashMap<>();

	/** Loads the library: not for the main thread. */
	public Library(Context context) {
		songs = Song.all(context, false);
		videos = Song.all(context, true);
		add(songs);
		add(videos);
	}

	private void add(List<Song> added) {
		for (Song song : added) {
			byId.put(song.id, song);
			byPath.put(song.path, song);
			bySize.computeIfAbsent(song.size, size -> new ArrayList<>()).add(song);
		}
	}

	/**
	 * The song that had this id, size and path. Ids change when a file is copied or the system rebuilds
	 * its library, names when it's renamed and sizes when its tags are edited, so any two of them are
	 * enough, or else the path, or a size that only one song has. Without a match, a song that keeps
	 * these values for later.
	 */
	public Song find(long id, long size, String path) {
		String name = new File(path).getName();
		Song song = byId.get(id);
		if (song != null && (song.size == size || song.fileName().equals(name))) return song;
		// Of several copies, rather the one that's still in its place
		Song inPlace = byPath.get(path);
		if (inPlace != null && inPlace.size == size) return inPlace;
		List<Song> sameSize = bySize.getOrDefault(size, List.of());
		for (Song other : sameSize) if (other.fileName().equals(name)) return other;
		if (inPlace != null) return inPlace;
		return sameSize.size() == 1 ? sameSize.get(0) : new Song(id, size, path);
	}

	/** The songs at these paths, in that order. */
	public List<Song> at(List<String> paths) {
		ArrayList<Song> songs = new ArrayList<>();
		for (String path : paths) songs.add(at(path));
		return songs;
	}

	public Song at(String path) {
		Song song = byPath.get(path);
		return song != null ? song : new Song(-1, new File(path).length(), path);
	}

	/** Total duration of the songs and videos in a folder and its subfolders. */
	public long durationIn(File folder) {
		String start = folder.getPath() + "/";
		long duration = 0;
		for (Song song : byPath.values()) if (song.path.startsWith(start)) duration += song.duration;
		return duration;
	}
}
