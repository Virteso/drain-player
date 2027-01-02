package com.infesto.drain.playlists;

import android.content.Context;

import com.infesto.drain.media.Library;
import com.infesto.drain.media.Song;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The user's playlists: one m3u file each in the app's own storage, named after the playlist. Before
 * each path is a comment line with the song's id and size, to find it again when its file was moved.
 */
public final class Playlists {
	private static final String SUFFIX = ".m3u";
	private static final String INFO = "#DRAIN:";

	private Playlists() {}

	private static File folder(Context context) {
		File folder = new File(context.getFilesDir(), "playlists");
		folder.mkdirs();
		return folder;
	}

	private static File file(Context context, String name) {
		return new File(folder(context), name + SUFFIX);
	}

	public static List<String> names(Context context) {
		ArrayList<String> names = new ArrayList<>();
		String[] files = folder(context).list();
		if (files != null) {
			for (String file : files) if (file.endsWith(SUFFIX)) names.add(file.substring(0, file.length() - SUFFIX.length()));
		}
		names.sort(String.CASE_INSENSITIVE_ORDER);
		return names;
	}

	/** A typed name as it can be used, or "" if nothing is left of it. */
	static String clean(String name) {
		return name.replaceAll("[/\\p{Cntrl}]", " ").trim();
	}

	static boolean exists(Context context, String name) {
		return file(context, name).exists();
	}

	public static long lastEdited(Context context, String name) {
		return file(context, name).lastModified();
	}

	/** The playlist's songs. What's stored about those that were moved is updated. */
	public static List<Song> read(Context context, String name, Library library) {
		File file = file(context, name);
		List<String> lines = PathList.read(file);
		// By path, as two entries can turn out to be the same song
		Map<String, Song> songs = new LinkedHashMap<>();
		long id = -1, size = -1;
		for (String line : lines) {
			if (line.startsWith(INFO)) {
				String[] info = line.substring(INFO.length()).split(",");
				id = Long.parseLong(info[0]);
				size = Long.parseLong(info[1]);
			} else {
				Song song = library.find(id, size, line);
				songs.putIfAbsent(song.path, song);
				id = -1;
				size = -1;
			}
		}
		List<Song> found = new ArrayList<>(songs.values());
		if (!lines(found).equals(lines)) {
			long edited = file.lastModified();
			// Not an edit by the user, so it keeps its place in the last edited order
			if (write(context, name, found)) file.setLastModified(edited);
		}
		return found;
	}

	/** Returns whether it worked. */
	public static boolean write(Context context, String name, List<Song> songs) {
		return PathList.write(file(context, name), lines(songs));
	}

	private static List<String> lines(List<Song> songs) {
		ArrayList<String> lines = new ArrayList<>();
		for (Song song : songs) {
			lines.add(INFO + song.id + "," + song.size);
			lines.add(song.path);
		}
		return lines;
	}

	/** Adds the songs that aren't in the playlist yet, or removes them all. Returns whether it worked. */
	static boolean change(Context context, String name, List<Song> songs, boolean add, Library library) {
		Map<String, Song> all = new LinkedHashMap<>();
		for (Song song : read(context, name, library)) all.put(song.path, song);
		for (Song song : songs) {
			if (add) all.putIfAbsent(song.path, song);
			else all.remove(song.path);
		}
		return write(context, name, new ArrayList<>(all.values()));
	}

	public static void rename(Context context, String from, String to) {
		file(context, from).renameTo(file(context, to));
	}

	static void delete(Context context, String name) {
		file(context, name).delete();
	}
}
