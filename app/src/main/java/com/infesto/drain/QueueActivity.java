package com.infesto.drain;

import android.app.AlertDialog;
import android.os.Bundle;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/** The queue: what's played, in playing order. */
public final class QueueActivity extends ListScreen {
	private Player player;
	private List<Song> songs = new ArrayList<>();
	/** The player's queueVersion that's shown. */
	private int shownVersion = -1;

	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);
		player = Player.get(this);
		build("Queue", null, Ui.button(this, R.drawable.ic_delete, "Clear queue", 48, this::clear), Ui.button(this, R.drawable.ic_playlist_add, "Create playlist from queue", 48, () -> PlaylistDialogs.createFromQueue(this)));
	}

	private void clear() {
		if (songs.size() < 2) return;
		new AlertDialog.Builder(this)
			.setMessage("Clear the queue? The current song stays.")
			.setNegativeButton("Cancel", null)
			.setPositiveButton("Clear", (dialog, which) -> player.remove(new HashSet<>(player.queue())))
			.show();
	}

	@Override
	void load() {
		int version = player.queueVersion();
		List<String> paths = player.queue();
		inBackground(() -> new Library(this).at(paths), found -> {
			if (version != player.queueVersion()) return; // changed meanwhile, and loading again
			boolean first = shownVersion < 0;
			shownVersion = version;
			songs = found;
			show(Row.of(songs), "The queue is empty");
			// With the song before it still visible
			if (first) list.setSelection(Math.max(0, paths.indexOf(player.path()) - 1));
		});
	}

	@Override
	void onPlayerChanged() {
		super.onPlayerChanged();
		if (shownVersion >= 0 && shownVersion != player.queueVersion()) load();
	}

	@Override
	void onClick(int position) {
		player.jumpTo(songs.get(position).path);
	}

	@Override
	Map<String, Runnable> menu(int position) {
		Song song = songs.get(position);
		Map<String, Runnable> menu = SongMenu.of(this, song);
		menu.remove(SongMenu.ADD_TO_QUEUE);
		if (song.path.equals(player.path())) menu.remove(SongMenu.PLAY_NEXT);
		else menu.put("Remove from queue", () -> player.remove(Set.of(song.path)));
		return menu;
	}

	@Override
	Supplier<List<String>> paths(List<Integer> positions) {
		List<String> paths = Song.pathsAt(songs, positions);
		return () -> paths;
	}

	@Override
	void editSelectionMenu(Map<String, Runnable> menu, List<Integer> positions) {
		List<String> paths = Song.pathsAt(songs, positions);
		menu.remove(SongMenu.ADD_TO_QUEUE);
		menu.put("Remove from queue", () -> player.remove(new HashSet<>(paths)));
	}
}
