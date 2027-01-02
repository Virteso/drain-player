package com.infesto.drain.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.media.MediaMetadataRetriever;
import android.text.format.DateUtils;
import android.text.format.Formatter;

import com.infesto.drain.browse.SongsActivity;
import com.infesto.drain.media.Group;
import com.infesto.drain.media.MediaFiles;
import com.infesto.drain.media.Song;
import com.infesto.drain.player.Player;
import com.infesto.drain.playlists.PlaylistDialogs;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/** The options of a song or video, or of a group of them. A menu maps the options to what they do. */
public final class SongMenu {
	public static final String PLAY_NEXT = "Play next";
	public static final String ADD_TO_QUEUE = "Add to queue";
	public static final String DELETE = "Delete files";

	private SongMenu() {}

	/** Options for a group of songs (a folder, artist, playlist, ...). The supplier runs on the IO thread. */
	public static Map<String, Runnable> of(Activity activity, Supplier<List<String>> paths) {
		Player player = Player.get(activity);
		Map<String, Runnable> menu = new LinkedHashMap<>();
		menu.put(PLAY_NEXT, () -> player.enqueue(paths, true));
		menu.put(ADD_TO_QUEUE, () -> player.enqueue(paths, false));
		menu.put("Playlists", () -> PlaylistDialogs.add(activity, paths));
		menu.put(DELETE, () -> DeleteDialog.show(activity, paths));
		return menu;
	}

	public static Map<String, Runnable> of(Activity activity, Song song) {
		Map<String, Runnable> menu = of(activity, () -> List.of(song.path));
		Runnable delete = menu.remove(DELETE);
		// Not for files the library doesn't know
		if (song.isKnown()) {
			menu.put("Go to artist", () -> SongsActivity.open(activity, Group.ARTIST, song));
			if (!song.album.isEmpty()) menu.put("Go to album", () -> SongsActivity.open(activity, Group.ALBUM, song));
		}
		menu.put("Info", () -> info(activity, song));
		if (MediaFiles.isFile(song.path)) menu.put("Delete file", delete);
		return menu;
	}

	public static void show(Activity activity, String title, Map<String, Runnable> menu) {
		List<Runnable> actions = new ArrayList<>(menu.values());
		new AlertDialog.Builder(activity)
			.setTitle(title)
			.setItems(menu.keySet().toArray(new String[0]), (dialog, which) -> actions.get(which).run())
			.show();
	}

	private static void info(Activity activity, Song song) {
		Ui.inBackground(activity, () -> {
			String type = null, bitrate = null;
			try (MediaMetadataRetriever tags = new MediaMetadataRetriever()) {
				tags.setDataSource(activity, MediaFiles.uri(song.path));
				type = tags.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE);
				bitrate = tags.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE);
			} catch (Exception e) {
				// Broken or missing file: shown without these
			}
			StringBuilder text = new StringBuilder();
			line(text, "Artist", song.artist);
			line(text, "Album", song.album);
			line(text, "Genre", song.genre);
			if (song.duration > 0) line(text, "Duration", Ui.time(song.duration));
			line(text, "Format", type);
			if (bitrate != null) line(text, "Bitrate", Integer.parseInt(bitrate) / 1000 + " kbps");
			line(text, "Size", Formatter.formatFileSize(activity, song.size));
			if (song.changed > 0) {
				line(text, "Changed", DateUtils.formatDateTime(activity, song.changed * 1000,
					DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_YEAR | DateUtils.FORMAT_SHOW_TIME));
			}
			line(text, "File", song.path);
			return text.toString().trim();
		}, text -> new AlertDialog.Builder(activity).setTitle(song.title).setMessage(text).setPositiveButton("Close", null).show());
	}

	private static void line(StringBuilder text, String label, String value) {
		if (value != null && !value.isEmpty()) text.append(label).append(": ").append(value).append('\n');
	}
}
