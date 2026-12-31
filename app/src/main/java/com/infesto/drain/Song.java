package com.infesto.drain;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.provider.MediaStore;
import android.provider.MediaStore.Audio.AudioColumns;

import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** An audio file in the system's media library, which has already read the tags of every file. */
final class Song {

	/** By artist, then in album order. */
	static final Comparator<Song> BY_ALBUM = Comparator.comparing((Song song) -> song.artist, String.CASE_INSENSITIVE_ORDER)
		.thenComparing(song -> song.album, String.CASE_INSENSITIVE_ORDER)
		.thenComparingInt(song -> song.track);

	/** The system's id for the file: stays when the file is moved on the device. */
	final long id;
	final long size;
	final String path;
	final String title;
	final String artist;
	final String album;
	final String genre;
	/** Identifies the album, as different ones can have the same name. */
	final long albumId;
	/** Number in the album. */
	final int track;
	/** In ms. */
	final long duration;
	/** When the file was last changed, in seconds since 1970. */
	final long changed;

	/** The song in the cursor's current row, with the columns of all. */
	private Song(Cursor cursor) {
		path = cursor.getString(0);
		title = known(cursor.getString(1), AudioFiles.title(path));
		artist = known(cursor.getString(2), "Unknown artist");
		album = known(cursor.getString(3), "");
		genre = known(cursor.getString(4), "Unknown genre");
		track = cursor.getInt(5);
		id = cursor.getLong(6);
		size = cursor.getLong(7);
		albumId = cursor.getLong(8);
		duration = cursor.getLong(9);
		changed = cursor.getLong(10);
	}

	/** For a file that isn't in the library: named after the file, which may not exist (anymore). */
	Song(long id, long size, String path) {
		this.id = id;
		this.size = size;
		this.path = path;
		title = AudioFiles.title(path);
		artist = new File(path).exists() ? "" : "File not found";
		album = genre = "";
		albumId = track = 0;
		duration = changed = 0;
	}

	/** With the extension. */
	String fileName() {
		return path.substring(path.lastIndexOf('/') + 1);
	}

	/** All songs, in no particular order. Not for the main thread. */
	static List<Song> all(Context context) {
		ArrayList<Song> songs = new ArrayList<>();
		String[] columns = {
			AudioColumns.DATA, AudioColumns.TITLE, AudioColumns.ARTIST, AudioColumns.ALBUM, AudioColumns.GENRE, AudioColumns.TRACK,
			AudioColumns._ID, AudioColumns.SIZE, AudioColumns.ALBUM_ID, AudioColumns.DURATION, AudioColumns.DATE_MODIFIED
		};
		// Everything but the system's sounds: also recordings, podcasts, ...
		String filter = AudioColumns.IS_RINGTONE + "=0 AND " + AudioColumns.IS_NOTIFICATION + "=0 AND " + AudioColumns.IS_ALARM + "=0";
		ContentResolver resolver = context.getContentResolver();
		try (Cursor cursor = resolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, columns, filter, null, null)) {
			while (cursor != null && cursor.moveToNext()) {
				if (!cursor.isNull(0)) songs.add(new Song(cursor));
			}
		}
		return songs;
	}

	/** Whether it's in the library, and so has tags. */
	boolean isKnown() {
		return !genre.isEmpty();
	}

	static List<String> paths(List<Song> songs) {
		ArrayList<String> paths = new ArrayList<>();
		for (Song song : songs) paths.add(song.path);
		return paths;
	}

	/** The songs whose covers can stand for all of them. */
	static List<Song> first(List<Song> songs) {
		return List.copyOf(songs.subList(0, Math.min(Covers.TRIED, songs.size())));
	}

	/** Paths of those at the given positions in the list. */
	static List<String> pathsAt(List<Song> songs, List<Integer> positions) {
		ArrayList<String> paths = new ArrayList<>();
		for (int position : positions) paths.add(songs.get(position).path);
		return paths;
	}

	private static String known(String tag, String otherwise) {
		return tag == null || tag.isBlank() || tag.equals(MediaStore.UNKNOWN_STRING) ? otherwise : tag;
	}
}
