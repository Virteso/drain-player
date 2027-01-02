package com.infesto.drain.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.infesto.drain.media.History;
import com.infesto.drain.media.MediaFiles;
import com.infesto.drain.player.Player;
import com.infesto.drain.video.Subtitles;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Supplier;

/** Deletes files and folders after asking, and if wanted the subtitles next to the files. */
public final class DeleteDialog {
	/** How long Android keeps what's in the trash (ms). */
	private static final long TRASH_TIME = 30L * 24 * 60 * 60 * 1000;
	/** More names than this aren't listed. */
	private static final int MAX_NAMES = 20;

	private DeleteDialog() {}

	/** The supplier runs on the IO thread. */
	public static void show(Activity activity, Supplier<List<String>> paths) {
		if (!ListScreen.canAccessAll(activity, "Deleting needs access to all files")) return;
		Player.IO.execute(() -> {
			List<File> chosen = new ArrayList<>();
			Set<File> subtitles = new TreeSet<>();
			for (String path : paths.get()) {
				if (!MediaFiles.isFile(path)) continue;
				chosen.add(new File(path));
				if (MediaFiles.isVideo(path)) subtitles.addAll(Subtitles.files(path));
			}
			String names = names(chosen);
			activity.runOnUiThread(() -> {
				if (!chosen.isEmpty() && !activity.isFinishing() && !activity.isDestroyed()) ask(activity, chosen, names, new ArrayList<>(subtitles));
			});
		});
	}

	private static void ask(Activity activity, List<File> chosen, String names, List<File> subtitles) {
		CheckBox related = new CheckBox(activity);
		related.setText("Also delete the subtitles:\n" + names(subtitles));
		related.setChecked(!subtitles.isEmpty());
		CheckBox permanently = new CheckBox(activity);
		permanently.setText("Delete permanently, instead of keeping it in the trash for 30 days");
		LinearLayout column = Ui.column(activity);
		Ui.pad(column, 20, 8);
		TextView list = Ui.text(activity, names, 15, Ui.TEXT);
		Ui.pad(list, 4, 8);
		column.addView(list);
		if (!subtitles.isEmpty()) column.addView(related);
		column.addView(permanently);
		ScrollView scroll = new ScrollView(activity);
		scroll.addView(column);
		new AlertDialog.Builder(activity)
			.setTitle(chosen.size() == 1 ? "Delete this?" : "Delete these " + chosen.size() + "?")
			.setView(scroll)
			.setNegativeButton("Cancel", null)
			.setPositiveButton("Delete", (dialog, which) -> {
				List<File> files = new ArrayList<>(chosen);
				if (related.isChecked()) files.addAll(subtitles);
				delete(activity, files, permanently.isChecked());
			})
			.show();
	}

	/** One per line; folders with how many files would go with them. */
	private static String names(List<File> files) {
		StringBuilder names = new StringBuilder();
		for (File file : files.subList(0, Math.min(files.size(), MAX_NAMES))) {
			names.append(file.getName());
			if (file.isDirectory()) {
				int count = count(file);
				names.append("/ with everything in it (").append(count).append(count == 1 ? " file)" : " files)");
			}
			names.append('\n');
		}
		if (files.size() > MAX_NAMES) names.append("and ").append(files.size() - MAX_NAMES).append(" more");
		return names.toString().trim();
	}

	private static int count(File folder) {
		int count = 0;
		File[] children = folder.listFiles();
		if (children != null) for (File child : children) count += child.isDirectory() ? count(child) : MediaFiles.isTrash(child.getName()) ? 0 : 1;
		return count;
	}

	private static void delete(Activity activity, List<File> files, boolean permanently) {
		Player.IO.execute(() -> {
			Set<String> deleted = new HashSet<>();
			List<File> failed = new ArrayList<>();
			for (File file : files) delete(file, permanently, deleted, failed);
			// Also if the screen was left meanwhile
			activity.runOnUiThread(() -> {
				if (!failed.isEmpty()) Ui.toast(activity, "Couldn't delete " + (failed.size() == 1 ? failed.get(0).getName() : failed.size() + " files"));
				Player.get(activity).forget(deleted);
				// After that, as it's remembered when it stops playing
				History.remove(activity, new ArrayList<>(deleted));
				if (activity instanceof ListScreen) ((ListScreen) activity).load();
			});
		});
	}

	private static void delete(File file, boolean permanently, Set<String> deleted, List<File> failed) {
		File[] children = file.listFiles();
		if (children != null) {
			for (File child : children) delete(child, permanently, deleted, failed);
			// Files in the trash stay in their folder, to be restored there. It can't be deleted then
			boolean isGone = file.delete();
			if (permanently && !isGone && failed.isEmpty()) failed.add(file);
		} else if (!file.isDirectory() && (permanently ? file.delete() : MediaFiles.isTrash(file.getName()) || trash(file))) {
			deleted.add(file.getPath());
		} else {
			failed.add(file);
		}
	}

	/** Files with such a name are in Android's trash, which deletes them at that time (s). */
	private static boolean trash(File file) {
		return file.renameTo(new File(file.getParentFile(), MediaFiles.TRASH + (System.currentTimeMillis() + TRASH_TIME) / 1000 + "-" + file.getName()));
	}
}
