package com.infesto.drain.media;

import android.content.ContentUris;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.util.Size;
import android.widget.ImageView;

import com.infesto.drain.ui.Ui;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * The small covers in lists; for videos, a frame. The system makes the thumbnails and keeps them on disk; those shown
 * recently are also kept in memory here. Views are only used on the main thread.
 */
public final class Covers {
	/** How many songs of a group are tried until one has a cover. */
	static final int TRIED = 4;

	private static final int SIZE_DP = 40;
	private static final int MEMORY = 8 << 20;

	/** Remembers that a song has no cover. */
	private static final Bitmap NONE = Bitmap.createBitmap(1, 1, Bitmap.Config.ALPHA_8);
	private static final LruCache<String, Bitmap> cache = new LruCache<>(MEMORY) {
		@Override
		protected int sizeOf(String key, Bitmap cover) {
			return cover.getAllocationByteCount();
		}
	};
	// Not Player.IO: a list being scrolled would hold up everything else
	private static final ExecutorService THREADS = Executors.newFixedThreadPool(2);
	private static final Handler MAIN = new Handler(Looper.getMainLooper());

	private Covers() {}

	public static ImageView newView(Context context) {
		ImageView view = new ImageView(context);
		int size = Ui.dp(context, SIZE_DP);
		view.setLayoutParams(Ui.size(size, size, 0));
		Ui.round(view, 4, Color.TRANSPARENT);
		return view;
	}

	/** Shows the first cover the songs have, or else (and until it's loaded) the tinted icon. */
	public static void show(ImageView view, List<Song> songs, int icon, int tint) {
		// The view may be reused for another row while its last cover is still loading
		Future<?> last = (Future<?>) view.getTag();
		if (last != null) last.cancel(false);
		view.setTag(null);

		for (Song song : songs) {
			Bitmap cover = cache.get(key(song));
			if (cover == null) {
				load(view, songs);
				break;
			}
			if (cover != NONE) {
				Ui.picture(view, cover, 0, 0, 0);
				return;
			}
		}
		Ui.picture(view, null, icon, tint, 8);
	}

	private static void load(ImageView view, List<Song> songs) {
		Context context = view.getContext().getApplicationContext();
		Future<?>[] task = new Future<?>[1];
		task[0] = THREADS.submit(() -> {
			Bitmap cover = NONE;
			for (Song song : songs) {
				cover = cache.get(key(song));
				if (cover == null) {
					cover = read(context, song);
					cache.put(key(song), cover);
				}
				if (cover != NONE) break;
			}
			Bitmap found = cover;
			// Set on the main thread before this runs there
			if (found != NONE) MAIN.post(() -> {
				if (view.getTag() == task[0]) Ui.picture(view, found, 0, 0, 0);
			});
		});
		view.setTag(task[0]);
	}

	private static Bitmap read(Context context, Song song) {
		int size = Ui.dp(context, SIZE_DP);
		try {
			return context.getContentResolver()
				.loadThumbnail(ContentUris.withAppendedId(Song.library(song.isVideo), song.id), new Size(size, size), null);
		} catch (IOException | RuntimeException e) {
			return NONE;
		}
	}

	/** Changes with the file, so a new cover is noticed. */
	private static String key(Song song) {
		return song.id + ":" + song.changed;
	}
}
