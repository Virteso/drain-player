package com.infesto.drain.settings;

import android.content.Context;
import android.content.SharedPreferences;

/** Everything the app stores, as plain SharedPreferences keys. */
public final class Prefs {
	// Settings
	public static final String ART = "album_art";
	public static final String RESUME = "resume_position";
	public static final String BLACK = "black_background";
	public static final String TAP_CLEARS = "tap_clears_queue";
	public static final String HISTORY = "video_history";
	public static final String SPLIT = "split_videos";
	public static final String SUBTITLES = "subtitles";
	public static final String HIDE = "hide_hidden_files";
	/** How far double tapping a video seeks, in seconds. */
	static final String TAP_SEEK = "double_tap_seek";

	// What was last played. The queue itself is in a file (see Player)
	public static final String PATH = "path";
	public static final String POSITION = "position";
	public static final String SHUFFLE = "shuffle";
	public static final String REPEAT = "repeat";

	/** The folder last shown in the library's files. */
	public static final String BROWSED = "browsed";
	/** The tab last shown in the library. */
	public static final String TAB = "library_tab";
	/** How the library is sorted (see SortBar). */
	public static final String SORT = "sort";
	public static final String SORT_REVERSED = "sort_reversed";

	private Prefs() {}

	public static SharedPreferences get(Context context) {
		return context.getSharedPreferences("settings", Context.MODE_PRIVATE);
	}

	public static int tapSeek(Context context) {
		return get(context).getInt(TAP_SEEK, 10);
	}

	/** One of the on/off settings, which are all on by default. */
	public static boolean isOn(Context context, String key) {
		return get(context).getBoolean(key, true);
	}
}
