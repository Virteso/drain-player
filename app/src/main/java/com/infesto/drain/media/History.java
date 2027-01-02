package com.infesto.drain.media;

import android.content.Context;
import android.content.SharedPreferences;

import com.infesto.drain.settings.Prefs;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Where each video was stopped, to continue it from there. Kept in its own preferences: the path as the
 * key, and "position,duration,time" as the value.
 */
public final class History {

	/** A watched video. Everything is in ms. */
	public static final class Entry {
		public final String path;
		public final int position;
		public final int duration;
		/** When it was last watched, since 1970. */
		public final long time;

		private Entry(String path, String stored) {
			this.path = path;
			String[] values = stored.split(",");
			position = Integer.parseInt(values[0]);
			duration = Integer.parseInt(values[1]);
			time = Long.parseLong(values[2]);
		}

		/** Whether only the end (such as the credits) was left. */
		public boolean isFinished() {
			return duration - position <= Math.min(duration / 20, 60_000);
		}
	}

	private History() {}

	private static SharedPreferences get(Context context) {
		return context.getSharedPreferences("history", Context.MODE_PRIVATE);
	}

	public static void save(Context context, String path, int position, int duration) {
		if (duration <= 0 || !MediaFiles.isFile(path) || !Prefs.isOn(context, Prefs.HISTORY)) return;
		get(context).edit().putString(path, position + "," + duration + "," + System.currentTimeMillis()).apply();
	}

	/** Where to continue a video: at its start if it's new or was finished, or while the history is off. */
	public static int position(Context context, String path) {
		String stored = Prefs.isOn(context, Prefs.HISTORY) ? get(context).getString(path, null) : null;
		if (stored == null) return 0;
		Entry entry = new Entry(path, stored);
		return entry.isFinished() ? 0 : entry.position;
	}

	/** The last watched first. */
	public static List<Entry> all(Context context) {
		List<Entry> entries = new ArrayList<>();
		for (Map.Entry<String, ?> stored : get(context).getAll().entrySet()) entries.add(new Entry(stored.getKey(), (String) stored.getValue()));
		entries.sort(Comparator.comparingLong((Entry entry) -> entry.time).reversed());
		return entries;
	}

	public static void remove(Context context, List<String> paths) {
		SharedPreferences.Editor editor = get(context).edit();
		for (String path : paths) editor.remove(path);
		editor.apply();
	}

	public static void clear(Context context) {
		get(context).edit().clear().apply();
	}
}
