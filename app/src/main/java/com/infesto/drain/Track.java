package com.infesto.drain;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;

/** What's shown about a file, from its tags. */
final class Track {
	/** Album art is scaled down to between this and twice this size (px). */
	private static final int ART_SIZE = 720;

	final String title;
	final String artist;
	final String album;
	final int duration;
	final Bitmap art;

	private Track(String title, String artist, String album, int duration, Bitmap art) {
		this.title = title;
		this.artist = artist;
		this.album = album;
		this.duration = duration;
		this.art = art;
	}

	/** Reads the tags; without readable ones, the title is the file name. Not for the main thread. */
	static Track read(String path, boolean withArt) {
		String title = null, artist = null, album = null;
		int duration = 0;
		Bitmap art = null;
		try (MediaMetadataRetriever tags = new MediaMetadataRetriever()) {
			tags.setDataSource(path);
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
		if (title == null || title.isBlank()) title = AudioFiles.title(path);
		return new Track(title, artist == null ? "" : artist, album == null ? "" : album, duration, art);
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
