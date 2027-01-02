package com.infesto.drain.browse;

import android.text.format.DateUtils;

import com.infesto.drain.R;
import com.infesto.drain.media.History;
import com.infesto.drain.media.Song;
import com.infesto.drain.settings.Prefs;
import com.infesto.drain.ui.ListScreen;
import com.infesto.drain.ui.SongMenu;
import com.infesto.drain.ui.Ui;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/** The watched videos, the last one first, and how far they were played. */
final class HistoryPage extends Page {
	private List<Song> videos = new ArrayList<>();

	HistoryPage(LibraryActivity screen) {
		super(screen);
	}

	@Override
	String[] permissions() {
		return new String[] {ListScreen.VIDEO};
	}

	@Override
	void load() {
		screen.withLibrary(library -> {
			videos = new ArrayList<>();
			List<ListScreen.Row> rows = new ArrayList<>();
			for (History.Entry entry : History.all(screen)) {
				Song video = library.at(entry.path);
				videos.add(video);
				String progress = entry.isFinished() ? "Finished" : Ui.time(entry.position) + " / " + Ui.time(entry.duration);
				rows.add(new ListScreen.Row(R.drawable.ic_video, List.of(video), video.title,
					progress + " · " + DateUtils.getRelativeTimeSpanString(entry.time), entry.path, true));
			}
			showRows(rows, Prefs.isOn(screen, Prefs.HISTORY) ? "No videos watched yet" : "The video history is off.\n\nTurn it on in the settings");
		});
	}

	@Override
	void onClick(int position) {
		screen.play(videos.get(position).path);
	}

	@Override
	Map<String, Runnable> menu(int position) {
		Map<String, Runnable> menu = SongMenu.of(screen, videos.get(position));
		editSelectionMenu(menu, List.of(position));
		return menu;
	}

	@Override
	void editSelectionMenu(Map<String, Runnable> menu, List<Integer> positions) {
		List<String> paths = Song.pathsAt(videos, positions);
		menu.put("Remove from history", () -> {
			History.remove(screen, paths);
			load();
		});
	}

	@Override
	Supplier<List<String>> paths(List<Integer> positions) {
		List<String> paths = Song.pathsAt(videos, positions);
		return () -> paths;
	}

	@Override
	boolean isSortable() {
		return false;
	}

	@Override
	int actionIcon() {
		return R.drawable.ic_delete;
	}

	@Override
	String actionLabel() {
		return "Clear history";
	}

	@Override
	void onAction() {
		if (videos.isEmpty()) return;
		Ui.confirm(screen, "Clear the history? All videos will start from the beginning.", "Clear", () -> {
			History.clear(screen);
			load();
		});
	}
}
