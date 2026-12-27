package com.infesto.drain;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.text.InputFilter;
import android.text.InputType;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.Toast;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** The dialogs for choosing and naming playlists. */
final class PlaylistDialogs {

	/** File names can be 255 bytes, and a character up to 4. */
	private static final int MAX_NAME = 60;

	private PlaylistDialogs() {}

	/**
	 * Shows the playlists with checkboxes for whether the songs at paths are in them: first those they
	 * are in, then the last edited ones. The supplier runs on the IO thread.
	 */
	static void add(Activity activity, Supplier<List<String>> paths) {
		Context context = activity.getApplicationContext();
		Player.IO.execute(() -> {
			Library library = new Library(context);
			List<Song> songs = library.at(paths.get());
			if (songs.isEmpty()) return;
			List<String> chosen = Song.paths(songs);
			List<String> names = Playlists.names(context);
			Map<String, Long> edited = new HashMap<>();
			Set<String> with = new HashSet<>();
			for (String name : names) {
				edited.put(name, Playlists.lastEdited(context, name));
				if (new HashSet<>(Song.paths(Playlists.read(context, name, library))).containsAll(chosen)) with.add(name);
			}
			names.sort(Comparator.comparing((String name) -> !with.contains(name)).thenComparing(edited::get, Comparator.reverseOrder()));
			activity.runOnUiThread(() -> {
				if (!activity.isFinishing()) show(activity, paths, library, songs, names, with);
			});
		});
	}

	private static void show(Activity activity, Supplier<List<String>> paths, Library library, List<Song> songs, List<String> names, Set<String> with) {
		LinearLayout title = Ui.row(activity);
		title.setPadding(Ui.dp(activity, 24), Ui.dp(activity, 12), Ui.dp(activity, 12), Ui.dp(activity, 4));
		title.addView(Ui.line(activity, "Playlists", 20, Ui.TEXT), Ui.size(0, Ui.WRAP, 1));
		AlertDialog.Builder builder = new AlertDialog.Builder(activity)
			.setCustomTitle(title)
			.setPositiveButton("✓", null)
			// A playlist shown behind the dialog may have changed
			.setOnDismissListener(dialog -> {
				if (activity instanceof ListScreen screen) screen.load();
			});
		if (names.isEmpty()) {
			builder.setMessage("No playlists");
		} else {
			boolean[] checked = new boolean[names.size()];
			for (int i = 0; i < checked.length; i++) checked[i] = with.contains(names.get(i));
			builder.setMultiChoiceItems(names.toArray(new String[0]), checked, (dialog, which, add) -> change(activity, names.get(which), songs, add, library));
		}
		AlertDialog dialog = builder.create();
		title.addView(
			Ui.button(activity, R.drawable.ic_add, "New playlist", 48, () ->
				create(activity, paths, () -> {
					// Opened again, with the new playlist
					dialog.dismiss();
					add(activity, paths);
				})
			)
		);
		dialog.show();
	}

	/** Asks for a name and creates a playlist with the songs at paths. The supplier runs on the IO thread. */
	static void create(Activity activity, Supplier<List<String>> paths) {
		create(activity, paths, () -> {
			Toast.makeText(activity, "Playlist created", Toast.LENGTH_SHORT).show();
			if (activity instanceof ListScreen screen) screen.load();
		});
	}

	static void createFromQueue(Activity activity) {
		List<String> paths = Player.get(activity).queue();
		if (paths.isEmpty()) Toast.makeText(activity, "The queue is empty", Toast.LENGTH_SHORT).show();
		else create(activity, () -> paths);
	}

	/** onCreated runs on the main thread, if the activity is still there. */
	private static void create(Activity activity, Supplier<List<String>> paths, Runnable onCreated) {
		name(activity, "New playlist", "", name -> {
			if (!isFree(activity, name)) return;
			Context context = activity.getApplicationContext();
			Player.IO.execute(() -> {
				boolean created = Playlists.write(context, name, new Library(context).at(paths.get()));
				activity.runOnUiThread(() -> {
					if (!created) Toast.makeText(context, "Couldn't save " + name, Toast.LENGTH_SHORT).show();
					else if (!activity.isFinishing()) onCreated.run();
				});
			});
		});
	}

	/** Deletes playlists once the user confirms it. onDeleted runs on the main thread, if the activity is still there. */
	static void delete(Activity activity, List<String> names, Runnable onDeleted) {
		String which = names.size() == 1 ? "the playlist " + names.get(0) : names.size() + " playlists";
		new AlertDialog.Builder(activity)
			.setMessage("Delete " + which + "? The music files stay.")
			.setNegativeButton("Cancel", null)
			.setPositiveButton("Delete", (dialog, button) -> {
				Context context = activity.getApplicationContext();
				// On the IO thread, after any change still being saved
				Player.IO.execute(() -> {
					for (String name : names) Playlists.delete(context, name);
					activity.runOnUiThread(() -> {
						if (!activity.isFinishing()) onDeleted.run();
					});
				});
			})
			.show();
	}

	private static void change(Activity activity, String name, List<Song> songs, boolean add, Library library) {
		Context context = activity.getApplicationContext();
		Player.IO.execute(() -> {
			if (Playlists.change(context, name, songs, add, library)) return;
			activity.runOnUiThread(() -> Toast.makeText(context, "Couldn't save " + name, Toast.LENGTH_SHORT).show());
		});
	}

	/** Whether a new playlist can have this name; tells the user if not. */
	static boolean isFree(Context context, String name) {
		boolean free = !Playlists.exists(context, name);
		if (!free) Toast.makeText(context, name + " already exists", Toast.LENGTH_SHORT).show();
		return free;
	}

	/** Asks for a playlist name; onName gets a usable one, which may exist already. */
	static void name(Activity activity, String title, String current, Consumer<String> onName) {
		EditText input = new EditText(activity);
		input.setSingleLine();
		input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
		input.setFilters(new InputFilter[] { new InputFilter.LengthFilter(MAX_NAME) });
		input.setHint("Name");
		input.setText(current);
		input.selectAll();
		FrameLayout frame = new FrameLayout(activity);
		Ui.pad(frame, 20, 8);
		frame.addView(input);
		AlertDialog dialog = new AlertDialog.Builder(activity)
			.setTitle(title)
			.setView(frame)
			.setNegativeButton("Cancel", null)
			.setPositiveButton("OK", (d, which) -> {
				String name = Playlists.clean(input.getText().toString());
				if (!name.isEmpty()) onName.accept(name);
			})
			.create();
		dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
		dialog.show();
		input.requestFocus();
	}
}
