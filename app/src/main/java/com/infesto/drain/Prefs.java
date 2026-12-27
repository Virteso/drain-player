package com.infesto.drain;

import android.content.Context;
import android.content.SharedPreferences;

/** Everything the app stores, as plain SharedPreferences keys. */
final class Prefs {
	// Settings
	static final String ART = "album_art";
	static final String RESUME = "resume_position";
	static final String BLACK = "black_background";
	static final String TAP_CLEARS = "tap_clears_queue";

	// What was last played. The queue itself is in a file (see Player)
	static final String PATH = "path";
	static final String POSITION = "position";
	static final String SHUFFLE = "shuffle";
	static final String REPEAT = "repeat";

	/** The folder last shown in the library's files. */
	static final String BROWSED = "browsed";
	/** The tab last shown in the library. */
	static final String TAB = "library_tab";
	/** How the library is sorted (see SortBar). */
	static final String SORT = "sort";
	static final String SORT_REVERSED = "sort_reversed";

	private Prefs() {}

	static SharedPreferences get(Context context) {
		return context.getSharedPreferences("settings", Context.MODE_PRIVATE);
	}

	/** One of the on/off settings, which are all on by default. */
	static boolean isOn(Context context, String key) {
		return get(context).getBoolean(key, true);
	}
}
