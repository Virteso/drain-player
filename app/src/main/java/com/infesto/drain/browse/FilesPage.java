package com.infesto.drain.browse;

import android.os.Environment;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;

import com.infesto.drain.R;
import com.infesto.drain.media.Library;
import com.infesto.drain.media.MediaFiles;
import com.infesto.drain.media.Song;
import com.infesto.drain.settings.Prefs;
import com.infesto.drain.ui.DeleteDialog;
import com.infesto.drain.ui.ListScreen;
import com.infesto.drain.ui.SongMenu;
import com.infesto.drain.ui.Ui;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Browses the folders, audio and video files on the device. The play button plays everything in
 * the folder as it's sorted, then its subfolders.
 */
final class FilesPage extends Page {
	private static final File NO_FOLDER = new File("");

	/** A folder, or a playable file if it has a song. */
	private static final class Entry {
		final File file;
		final String name;
		final long changed;
		final long duration;
		final Song song;

		Entry(File file, String name, long duration, Song song) {
			this.file = file;
			this.name = name;
			this.changed = file.lastModified();
			this.duration = duration;
			this.song = song;
		}
	}

	/** The storages' top folders (internal, SD card, ...) and their names. */
	private final Map<File, String> storages = new LinkedHashMap<>();
	/** The shown folder; null for the list of storages. */
	private File folder;
	private List<Entry> entries = new ArrayList<>();

	FilesPage(LibraryActivity screen) {
		super(screen);
		for (StorageVolume volume : screen.getSystemService(StorageManager.class).getStorageVolumes()) {
			if (volume.getDirectory() != null) storages.put(volume.getDirectory(), volume.getDescription(screen));
		}
		if (storages.isEmpty()) storages.put(Environment.getExternalStorageDirectory(), "Storage");
		String last = Prefs.get(screen).getString(Prefs.BROWSED, null);
		folder = last == null ? storages.keySet().iterator().next() : new File(last);
	}

	/** The folder above the shown one: null at the top, NO_FOLDER for the storage list. */
	private File parent() {
		if (folder == null) return null;
		if (storages.containsKey(folder)) return storages.size() > 1 ? NO_FOLDER : null;
		return folder.getParentFile();
	}

	private String name(File file) {
		return storages.getOrDefault(file, file.getName());
	}

	@Override
	String title() {
		return folder == null ? "Storages" : name(folder);
	}

	@Override
	boolean canHide() {
		return true;
	}

	@Override
	boolean hasAction() {
		return folder != null;
	}

	@Override
	void onAction() {
		File shown = folder;
		screen.play(() -> paths(shown, new Library(screen)));
	}

	/** Goes to a folder, or to the storage list for NO_FOLDER. */
	private void browse(File target) {
		folder = target == NO_FOLDER ? null : target;
		screen.showPage();
	}

	@Override
	void load() {
		File shown = folder;
		screen.withLibrary(library -> Ui.inBackground(screen, () -> list(shown, library), found -> {
			if (folder != shown) return;
			// The last browsed folder may be gone (deleted, card removed)
			File first = storages.keySet().iterator().next();
			if (found == null && !first.equals(shown)) {
				browse(first);
				return;
			}
			if (!isShown()) return;
			entries = found == null ? new ArrayList<>() : found;
			File parent = parent();
			if (parent != null) entries.add(0, new Entry(parent, "..", 0, null));
			if (shown != null) Prefs.get(screen).edit().putString(Prefs.BROWSED, shown.getPath()).apply();
			List<ListScreen.Row> rows = new ArrayList<>();
			for (Entry entry : entries) {
				boolean isFolder = entry.song == null;
				rows.add(new ListScreen.Row(isFolder ? R.drawable.ic_folder : ListScreen.icon(entry.file.getPath()), isFolder ? List.of() : List.of(entry.song), entry.name,
					entry.duration > 0 ? Ui.time(entry.duration) : "", entry.file.equals(parent) ? null : entry.file.getPath(), !isFolder));
			}
			showRows(rows, "Nothing to play here");
		}));
	}

	/** What's in a folder (or the storages for null), folders first; null if the folder doesn't exist. */
	private List<Entry> list(File shown, Library library) {
		List<File> folders = new ArrayList<>();
		List<File> files = new ArrayList<>();
		if (shown == null) folders.addAll(storages.keySet());
		else if (!shown.isDirectory()) return null;
		else MediaFiles.list(shown, !Prefs.isOn(screen, Prefs.HIDE), folders, files);

		List<Entry> found = new ArrayList<>();
		for (File file : folders) found.add(new Entry(file, name(file), library.durationIn(file), null));
		sort(found);
		List<Entry> songs = new ArrayList<>();
		for (File file : files) {
			Song song = library.at(file.getPath());
			songs.add(new Entry(file, file.getName(), song.duration, song));
		}
		sort(songs);
		found.addAll(songs);
		return found;
	}

	/** Paths of the files in a folder, with those of its subfolders after them, all in the order they're shown. */
	private List<String> paths(File shown, Library library) {
		List<String> paths = new ArrayList<>();
		List<String> below = new ArrayList<>();
		List<Entry> found = list(shown, library);
		if (found == null) return paths;
		for (Entry entry : found) {
			if (entry.song != null) paths.add(entry.file.getPath());
			else below.addAll(paths(entry.file, library));
		}
		paths.addAll(below);
		return paths;
	}

	private void sort(List<Entry> list) {
		screen.sort.sort(list, entry -> entry.name, entry -> entry.changed, entry -> entry.duration);
	}

	@Override
	void onClick(int position) {
		Entry entry = entries.get(position);
		if (entry.song == null) {
			browse(entry.file);
		} else {
			screen.play(entry.file.getPath());
		}
	}

	@Override
	Map<String, Runnable> menu(int position) {
		Entry entry = entries.get(position);
		if (entry.song != null) return SongMenu.of(screen, entry.song);
		Map<String, Runnable> menu = SongMenu.of(screen, paths(List.of(position)));
		editSelectionMenu(menu, List.of(position));
		return menu;
	}

	/** Deletes whole folders, not only what can be played in them. Storages can't be deleted. */
	@Override
	void editSelectionMenu(Map<String, Runnable> menu, List<Integer> positions) {
		menu.remove(SongMenu.DELETE);
		if (folder == null) return;
		List<String> chosen = new ArrayList<>();
		for (int position : positions) chosen.add(entries.get(position).file.getPath());
		menu.put("Delete", () -> DeleteDialog.show(screen, () -> chosen));
	}

	@Override
	Supplier<List<String>> paths(List<Integer> positions) {
		List<Entry> chosen = new ArrayList<>();
		for (int position : positions) chosen.add(entries.get(position));
		return () -> {
			Library library = new Library(screen);
			List<String> paths = new ArrayList<>();
			for (Entry entry : chosen) {
				if (entry.song != null) paths.add(entry.file.getPath());
				else paths.addAll(paths(entry.file, library));
			}
			return paths;
		};
	}

	/** Back goes to the parent folder, and closes the library at the top. */
	@Override
	boolean canGoBack() {
		return parent() != null;
	}

	@Override
	void goBack() {
		browse(parent());
	}
}
