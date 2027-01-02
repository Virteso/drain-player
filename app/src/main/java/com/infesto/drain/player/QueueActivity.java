package com.infesto.drain.player;

import android.os.Bundle;

import com.infesto.drain.R;
import com.infesto.drain.media.Library;
import com.infesto.drain.media.Song;
import com.infesto.drain.playlists.PlaylistDialogs;
import com.infesto.drain.ui.ListScreen;
import com.infesto.drain.ui.SongMenu;
import com.infesto.drain.ui.Ui;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The queue: what's played, in playing order. */
public final class QueueActivity extends ListScreen {
	private Player player;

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
		Ui.confirm(this, "Clear the queue? What's playing stays.", "Clear", () -> player.remove(new HashSet<>(player.queue())));
	}

	@Override
	public void load() {
		int version = player.queueVersion();
		List<String> paths = player.queue();
		Ui.inBackground(this, () -> new Library(this).at(paths), found -> {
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
	protected void onPlayerChanged() {
		super.onPlayerChanged();
		if (shownVersion >= 0 && shownVersion != player.queueVersion()) load();
	}

	@Override
	protected void onClick(int position) {
		Song song = songs.get(position);
		player.jumpTo(song.path);
		// A video needs its screen
		if (song.isVideo) showPlayer();
	}

	@Override
	protected Map<String, Runnable> menu(int position) {
		Song song = songs.get(position);
		Map<String, Runnable> menu = SongMenu.of(this, song);
		menu.remove(SongMenu.ADD_TO_QUEUE);
		if (song.path.equals(player.path())) menu.remove(SongMenu.PLAY_NEXT);
		else menu.put("Remove from queue", () -> player.remove(Set.of(song.path)));
		return menu;
	}

	@Override
	protected void editSelectionMenu(Map<String, Runnable> menu, List<Integer> positions) {
		List<String> paths = Song.pathsAt(songs, positions);
		menu.remove(SongMenu.ADD_TO_QUEUE);
		menu.put("Remove from queue", () -> player.remove(new HashSet<>(paths)));
	}
}
