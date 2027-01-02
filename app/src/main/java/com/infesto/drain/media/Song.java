package com.infesto.drain.media;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.MediaStore;
import android.provider.MediaStore.Audio.AudioColumns;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/** An audio or video file in the system's media library, which has already read the tags of every file. */
public final class Song {

	/** By artist, then in album order. */
	static final Comparator<Song> BY_ALBUM = Comparator.comparing((Song song) -> song.artist, String.CASE_INSENSITIVE_ORDER)
		.thenComparing(song -> song.album, String.CASE_INSENSITIVE_ORDER)
		.thenComparingInt(song -> song.track);

	/** The system's id for the file: stays when the file is moved on the device. */
	public final long id;
	public final long size;
	public final String path;
	public final boolean isVideo;
	public final String title;
	public final String artist;
	public final String album;
	public final String genre;
	/** Identifies the album, as different ones can have the same name. */
	final long albumId;
	/** Number in the album. */
	final int track;
	/** In ms. */
	public final long duration;
	/** When the file was last changed, in seconds since 1970. */
	public final long changed;

	/** The song in the cursor's current row, with the columns of all. */
	private Song(Cursor cursor) {
		path = cursor.getString(0);
		isVideo = MediaFiles.isVideo(path);
		title = known(cursor.getString(1), MediaFiles.title(path));
		id = cursor.getLong(3);
		size = cursor.getLong(4);
		duration = cursor.getLong(5);
		changed = cursor.getLong(6);
		boolean tagged = cursor.getColumnCount() > 7;
		artist = known(cursor.getString(2), tagged ? "Unknown artist" : "");
		album = tagged ? known(cursor.getString(7), "") : "";
		genre = tagged ? known(cursor.getString(8), "Unknown genre") : "";
		track = tagged ? cursor.getInt(9) : 0;
		albumId = tagged ? cursor.getLong(10) : 0;
	}

	/** For a file that isn't in the library: named after the file, which may not exist (anymore). */
	Song(long id, long size, String path) {
		this.id = id;
		this.size = size;
		this.path = path;
		isVideo = MediaFiles.isVideo(path);
		title = MediaFiles.title(path);
		artist = !MediaFiles.isFile(path) || new File(path).exists() ? "" : "File not found";
		album = genre = "";
		albumId = track = 0;
		duration = changed = 0;
	}

	/** With the extension. */
	String fileName() {
		return path.substring(path.lastIndexOf('/') + 1);
	}

	/** All songs or all videos, in no particular order. Not for the main thread. */
	static List<Song> all(Context context, boolean videos) {
		ArrayList<Song> songs = new ArrayList<>();
		String[] columns = {
			AudioColumns.DATA, AudioColumns.TITLE, AudioColumns.ARTIST, AudioColumns._ID, AudioColumns.SIZE, AudioColumns.DURATION, AudioColumns.DATE_MODIFIED,
			// Only songs have these
			AudioColumns.ALBUM, AudioColumns.GENRE, AudioColumns.TRACK, AudioColumns.ALBUM_ID
		};
		if (videos) columns = Arrays.copyOf(columns, 7);
		// Everything but the system's sounds: also recordings, podcasts, ...
		String filter = AudioColumns.IS_RINGTONE + "=0 AND " + AudioColumns.IS_NOTIFICATION + "=0 AND " + AudioColumns.IS_ALARM + "=0";
		ContentResolver resolver = context.getContentResolver();
		try (Cursor cursor = resolver.query(library(videos), columns, videos ? null : filter, null, null)) {
			while (cursor != null && cursor.moveToNext()) {
				if (!cursor.isNull(0)) songs.add(new Song(cursor));
			}
		}
		return songs;
	}

	/** Where the system's media library has the songs or videos. */
	static Uri library(boolean videos) {
		return videos ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI : MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
	}

	/** Whether it's a song in the library, and so has tags. */
	public boolean isKnown() {
		return !genre.isEmpty();
	}

	public static List<String> paths(List<Song> songs) {
		ArrayList<String> paths = new ArrayList<>();
		for (Song song : songs) paths.add(song.path);
		return paths;
	}

	/** The songs whose covers can stand for all of them. */
	public static List<Song> first(List<Song> songs) {
		return List.copyOf(songs.subList(0, Math.min(Covers.TRIED, songs.size())));
	}

	/** Paths of those at the given positions in the list. */
	public static List<String> pathsAt(List<Song> songs, List<Integer> positions) {
		ArrayList<String> paths = new ArrayList<>();
		for (int position : positions) paths.add(songs.get(position).path);
		return paths;
	}

	private static String known(String tag, String otherwise) {
		return tag == null || tag.isBlank() || tag.equals(MediaStore.UNKNOWN_STRING) ? otherwise : tag;
	}
}
