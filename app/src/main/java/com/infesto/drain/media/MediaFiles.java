package com.infesto.drain.media;

import android.content.Context;
import android.database.Cursor;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Finds folders, audio and video files. Reads the disk: not for the main thread. */
public final class MediaFiles {
	private static final Set<String> EXTENSIONS = Set.of("mp3", "m4a", "m4b", "aac", "flac", "ogg", "oga", "ogx", "opus", "wav", "mka", "amr");

	/** How the names of files in Android's trash start. */
	public static final String TRASH = ".trashed-";

	private MediaFiles() {}

	public static boolean isTrash(String name) {
		return name.startsWith(TRASH);
	}

	/** Whether everything in a folder is in the trash, so it was deleted. */
	private static boolean isTrashed(File folder) {
		File[] children = folder.listFiles();
		if (children == null || children.length == 0) return false;
		for (File child : children) if (!isTrash(child.getName()) && !(child.isDirectory() && isTrashed(child))) return false;
		return true;
	}

	private static String extension(String path) {
		return path.substring(path.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
	}

	/** Whether it's the path of a file, and not the address of a video that another app only lent (see find). */
	public static boolean isFile(String path) {
		return path.startsWith("/");
	}

	/** The path of a video opened from another app, or its address if it's not in the library. */
	public static String find(Context context, Uri uri) {
		if ("file".equals(uri.getScheme())) return uri.getPath();
		try (Cursor cursor = context.getContentResolver().query(uri, new String[] {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}, null, null, null)) {
			if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0) && cursor.getLong(1) > 0) {
				String path = new Library(context).find(-1, cursor.getLong(1), cursor.getString(0)).path;
				if (isFile(path)) return path;
			}
		} catch (RuntimeException e) {
			// Not every app answers this
		}
		return uri.toString();
	}

	/** To open a file, or what another app lent. */
	public static Uri uri(String path) {
		return isFile(path) ? Uri.fromFile(new File(path)) : Uri.parse(path);
	}

	public static ParcelFileDescriptor open(Context context, String path) throws IOException {
		return context.getContentResolver().openFileDescriptor(uri(path), "r");
	}

	/** Opens a file in the extractor, and selects the sound that's played: the first. Returns null if there's none. */
	public static MediaFormat selectSound(Context context, MediaExtractor extractor, String path) throws IOException {
		extractor.setDataSource(context, uri(path), null);
		for (int i = 0; i < extractor.getTrackCount(); i++) {
			MediaFormat format = extractor.getTrackFormat(i);
			if (!format.getString(MediaFormat.KEY_MIME).startsWith("audio/")) continue;
			extractor.selectTrack(i);
			return format;
		}
		return null;
	}

	/** Goes by the extension, as the system's media library does. Doesn't read the disk. */
	public static boolean isVideo(String path) {
		if (path.startsWith("content:")) return true;
		String type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension(path));
		return type != null && type.startsWith("video/");
	}

	private static boolean isPlayable(String name) {
		return EXTENSIONS.contains(extension(name)) || isVideo(name);
	}

	/** File name without the folder and extension. */
	public static String title(String path) {
		if (path.startsWith("content:")) return "Video";
		String name = path.substring(path.lastIndexOf('/') + 1);
		int dot = name.lastIndexOf('.');
		return dot > 0 ? name.substring(0, dot) : name;
	}

	/** Adds the subfolders and playable files of folder, each sorted by name. */
	public static void list(File folder, boolean withHidden, List<File> folders, List<File> files) {
		File[] children = folder.listFiles();
		if (children == null) return;
		Arrays.sort(children, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
		for (File child : children) {
			if (!withHidden && child.getName().startsWith(".")) continue;
			// By name first: asking the disk about every file is slow in big folders
			if (isPlayable(child.getName())) {
				files.add(child);
			} else if (child.isDirectory() && (withHidden || !isTrashed(child))) {
				folders.add(child);
			}
		}
	}
}
