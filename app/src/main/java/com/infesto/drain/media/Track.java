package com.infesto.drain.media;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;
import android.net.Uri;

/** What's shown about a file, from its tags. */
public final class Track {
	/** Album art is scaled down to between this and twice this size (px). */
	private static final int ART_SIZE = 720;

	public final String title;
	public final String artist;
	public final String album;
	public final int duration;
	public final Bitmap art;

	/** Reads the tags; without readable ones, the title is the file name. Not for the main thread. */
	public Track(Context context, String path, boolean withArt) {
		String title = null, artist = null, album = null;
		int duration = 0;
		Bitmap art = null;
		try (MediaMetadataRetriever tags = new MediaMetadataRetriever()) {
			if (MediaFiles.isFile(path)) tags.setDataSource(path);
			else tags.setDataSource(context, Uri.parse(path));
			title = tags.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE);
			artist = tags.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST);
			album = tags.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM);
			String length = tags.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
			if (length != null) duration = Integer.parseInt(length);
			byte[] picture = withArt ? tags.getEmbeddedPicture() : null;
			if (picture != null) art = decode(picture);
		} catch (Exception e) {
			// Broken or unreadable file: shown by its name, and playing it reports the problem
		}
		this.title = title == null || title.isBlank() ? MediaFiles.title(path) : title;
		this.artist = artist == null ? "" : artist;
		this.album = album == null ? "" : album;
		this.duration = duration;
		this.art = art;
	}

	private static Bitmap decode(byte[] picture) {
		BitmapFactory.Options options = new BitmapFactory.Options();
		options.inJustDecodeBounds = true;
		BitmapFactory.decodeByteArray(picture, 0, picture.length, options);
		options.inJustDecodeBounds = false;
		options.inSampleSize = Math.max(1, Integer.highestOneBit(Math.max(1, Math.min(options.outWidth, options.outHeight) / ART_SIZE)));
		return BitmapFactory.decodeByteArray(picture, 0, picture.length, options);
	}
}
