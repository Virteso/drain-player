package com.infesto.drain;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Base of the screens that are a list: a title bar over rows with an icon, title and subtitle.
 * Also asks for access to the music, which they all need.
 */
abstract class ListScreen extends Activity {
	private static final String PERMISSION = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
		? Manifest.permission.READ_MEDIA_AUDIO : Manifest.permission.READ_EXTERNAL_STORAGE;

	/**
	 * A row. The key identifies it (a song's is its path); rows without one can't be selected and have no
	 * menu. The icon is shown if none of the covers' songs has a cover.
	 */
	record Row(int icon, List<Song> covers, String title, String subtitle, String key, boolean isSong) {
		static Row of(Song song) {
			return new Row(R.drawable.ic_note, List.of(song), song.title, song.duration > 0 ? song.artist + " · " + Ui.time(song.duration) : song.artist, song.path, true);
		}

		static List<Row> of(List<Song> songs) {
			List<Row> rows = new ArrayList<>();
			for (Song song : songs) rows.add(of(song));
			return rows;
		}
	}

	private List<Row> rows = new ArrayList<>();
	/** Keys of the selected rows. While there are any, tapping a row selects it too. */
	private final Set<String> selected = new HashSet<>();
	private TextView empty;
	private final Runnable listener = this::onPlayerChanged;
	private String shownPath;
	private boolean showCovers;

	private TextView title;
	/** The title while nothing is selected. */
	private String heading;
	private LinearLayout normalButtons;
	private LinearLayout selectionButtons;
	private ImageButton selectAll;
	private Object backCallback;
	ListView list;

	private final BaseAdapter adapter = new BaseAdapter() {
		@Override
		public int getCount() {
			return rows.size();
		}

		@Override
		public Object getItem(int position) {
			return rows.get(position);
		}

		@Override
		public long getItemId(int position) {
			return position;
		}

		@Override
		public View getView(int position, View old, ViewGroup parent) {
			LinearLayout view = old == null ? newRow() : (LinearLayout) old;
			ImageView icon = (ImageView) view.getChildAt(0);
			LinearLayout texts = (LinearLayout) view.getChildAt(1);
			TextView name = (TextView) texts.getChildAt(0);
			TextView subtitle = (TextView) texts.getChildAt(1);
			View menu = view.getChildAt(2);
			Row row = rows.get(position);
			boolean isCurrent = row.isSong && row.key.equals(shownPath);
			int accent = Ui.accent(ListScreen.this);
			boolean isSelected = selected.contains(row.key);
			Covers.show(icon, isSelected || !showCovers ? List.of() : row.covers, isSelected ? R.drawable.ic_check : row.icon,
				!row.isSong || isCurrent || isSelected ? accent : Ui.DIM);
			view.setBackgroundColor(isSelected ? accent & 0x33FFFFFF : 0);
			view.setSelected(isSelected);
			name.setText(row.title);
			name.setTextColor(isCurrent ? accent : Ui.TEXT);
			subtitle.setText(row.subtitle);
			subtitle.setVisibility(row.subtitle.isEmpty() ? View.GONE : View.VISIBLE);
			menu.setVisibility(row.key != null && selected.isEmpty() ? View.VISIBLE : View.INVISIBLE);
			menu.setTag(position);
			return view;
		}
	};

	// --- For the screens ---

	/**
	 * Builds the screen, with buttons in the title bar, which others replace while rows are selected; the header
	 * (between title bar and list) can be null.
	 */
	void build(String text, View header, View... buttons) {
		heading = text;
		title = Ui.line(this, text, 20, Ui.TEXT);
		normalButtons = Ui.row(this);
		for (View button : buttons) normalButtons.addView(button);
		selectAll = Ui.button(this, R.drawable.ic_select_all, "", 48, this::toggleAll);
		selectionButtons = Ui.row(this);
		selectionButtons.addView(selectAll);
		selectionButtons.addView(Ui.button(this, R.drawable.ic_more, "Options for the selection", 48, this::showSelectionMenu));
		selectionButtons.setVisibility(View.GONE);
		list = new ListView(this);
		list.setDivider(null);
		list.setFastScrollEnabled(true);
		// On the left, as it would take the touches of the menu buttons
		list.setVerticalScrollbarPosition(View.SCROLLBAR_POSITION_LEFT);
		list.setAdapter(adapter);
		list.setOnItemClickListener((parent, view, position, id) -> {
			if (selected.isEmpty()) onClick(position);
			else toggle(position);
		});
		list.setOnItemLongClickListener((parent, view, position, id) -> {
			toggle(position);
			return true;
		});
		empty = Ui.text(this, "", 16, Ui.DIM);
		empty.setGravity(Gravity.CENTER);
		Ui.pad(empty, 32, 32);
		FrameLayout content = new FrameLayout(this);
		content.addView(list);
		content.addView(empty);

		LinearLayout root = Ui.column(this);
		root.addView(Ui.titleBar(this, title, () -> {
			if (selected.isEmpty()) finish();
			else clearSelection();
		}, normalButtons, selectionButtons));
		if (header != null) root.addView(header);
		root.addView(content, Ui.size(Ui.MATCH, 0, 1));
		Ui.show(this, root);
	}

	/** Loads what's shown and passes it to show. Called whenever the screen appears, with access to the music. */
	abstract void load();

	abstract void onClick(int position);

	/** The options of one row. */
	abstract Map<String, Runnable> menu(int position);

	/** The songs of rows, given by their positions now. The supplier runs on the IO thread, maybe after they changed. */
	abstract Supplier<List<String>> paths(List<Integer> positions);

	/** Changes the options for the selected rows. */
	void editSelectionMenu(Map<String, Runnable> menu, List<Integer> positions) {}

	/** Whether back stays in this screen. */
	boolean canGoBack() {
		return false;
	}

	void goBack() {}

	void setHeading(String text) {
		heading = text;
		updateSelection();
	}

	/** Shows the rows, keeping the scroll position and what's selected, or the text if there are none. */
	void show(List<Row> newRows, String emptyText) {
		rows = newRows;
		selected.retainAll(selectableKeys());
		updateSelection();
		empty.setText(emptyText);
		empty.setOnClickListener(null);
		empty.setClickable(false);
		empty.setVisibility(rows.isEmpty() ? View.VISIBLE : View.GONE);
	}

	/** Runs loading on the IO thread, then showing with its result on the main thread, unless the screen is gone. */
	<T> void inBackground(Supplier<T> loading, Consumer<T> showing) {
		Player.IO.execute(() -> {
			T result = loading.get();
			runOnUiThread(() -> {
				if (!isDestroyed()) showing.accept(result);
			});
		});
	}

	/** Plays a list of songs as the queue (see Player.open), and goes to the player. */
	void play(Supplier<List<String>> paths) {
		Player.get(this).open(paths);
		showPlayer();
	}

	/** Plays just one song, and goes to the player. */
	void play(String path) {
		Player.get(this).playNow(path);
		showPlayer();
	}

	private void showPlayer() {
		startActivity(new Intent(this, PlayerActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
	}

	// --- Selecting ---

	private Set<String> selectableKeys() {
		Set<String> keys = new HashSet<>();
		for (Row row : rows) if (row.key != null) keys.add(row.key);
		return keys;
	}

	private void toggle(int position) {
		String key = rows.get(position).key;
		if (key == null) return;
		if (!selected.remove(key)) selected.add(key);
		updateSelection();
	}

	private void toggleAll() {
		Set<String> all = selectableKeys();
		if (selected.equals(all)) selected.clear();
		else selected.addAll(all);
		updateSelection();
	}

	private void clearSelection() {
		selected.clear();
		updateSelection();
	}

	private void updateSelection() {
		boolean selecting = !selected.isEmpty();
		title.setText(selecting ? selected.size() + " selected" : heading);
		normalButtons.setVisibility(selecting ? View.GONE : View.VISIBLE);
		selectionButtons.setVisibility(selecting ? View.VISIBLE : View.GONE);
		boolean all = selecting && selected.equals(selectableKeys());
		selectAll.setImageResource(all ? R.drawable.ic_select_none : R.drawable.ic_select_all);
		selectAll.setContentDescription(all ? "Select none" : "Select all");
		adapter.notifyDataSetChanged();
		updateBack();
	}

	private void showSelectionMenu() {
		List<Integer> positions = new ArrayList<>();
		for (int i = 0; i < rows.size(); i++) if (selected.contains(rows.get(i).key)) positions.add(i);
		Supplier<List<String>> paths = paths(positions);
		Map<String, Runnable> menu = new LinkedHashMap<>();
		menu.put("Play", () -> play(paths));
		menu.putAll(SongMenu.of(this, paths));
		menu.put("Create playlist", () -> PlaylistDialogs.create(this, paths));
		editSelectionMenu(menu, positions);
		menu.replaceAll((label, action) -> () -> {
			clearSelection();
			action.run();
		});
		SongMenu.show(this, title.getText().toString(), menu);
	}

	// --- Back: ends selecting first ---

	private void onBack() {
		if (selected.isEmpty()) goBack();
		else clearSelection();
	}

	private void updateBack() {
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return;
		boolean wanted = !selected.isEmpty() || canGoBack();
		if (wanted && backCallback == null) {
			OnBackInvokedCallback callback = this::onBack;
			getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
			backCallback = callback;
		} else if (!wanted && backCallback != null) {
			getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback((OnBackInvokedCallback) backCallback);
			backCallback = null;
		}
	}

	/** Only called before Android 13 (see updateBack). */
	@Override
	@SuppressLint("GestureBackNavigation")
	@SuppressWarnings("deprecation")
	public void onBackPressed() {
		if (!selected.isEmpty() || canGoBack()) onBack();
		else super.onBackPressed();
	}

	// --- Lifecycle and access ---

	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);
		if (state == null && !isAllowed()) requestPermissions(new String[] {PERMISSION}, 0);
	}

	/** Also after coming back from the app's system settings, where the access may have changed. */
	@Override
	protected void onStart() {
		super.onStart();
		showCovers = Prefs.isOn(this, Prefs.ART);
		Player.get(this).addListener(listener);
		onPlayerChanged();
		refresh();
	}

	@Override
	protected void onStop() {
		super.onStop();
		Player.get(this).removeListener(listener);
	}

	/** The player's track or state changed. */
	void onPlayerChanged() {
		String path = Player.get(this).path();
		if (TextUtils.equals(path, shownPath)) return;
		shownPath = path;
		adapter.notifyDataSetChanged();
	}

	@Override
	public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
		// No results: the request was interrupted
		if (results.length > 0) refresh();
	}

	/** Loads the list, or asks for access if it's missing. */
	void refresh() {
		if (isAllowed()) {
			load();
		} else {
			show(new ArrayList<>(), "Drain Player needs access to your music.\n\nTap to allow it");
			empty.setOnClickListener(view -> askAgain());
		}
	}

	boolean isAllowed() {
		return checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED;
	}

	/** Asks for access again, in the system settings once Android no longer shows its dialog. */
	private void askAgain() {
		if (shouldShowRequestPermissionRationale(PERMISSION)) requestPermissions(new String[] {PERMISSION}, 0);
		else startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", getPackageName(), null)));
	}

	private LinearLayout newRow() {
		LinearLayout row = Ui.row(this);
		row.setPadding(Ui.dp(this, 12), Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4));
		row.setMinimumHeight(Ui.dp(this, 56));
		row.addView(Covers.newView(this));
		LinearLayout texts = Ui.column(this);
		TextView name = Ui.text(this, "", 16, Ui.TEXT);
		name.setMaxLines(2);
		name.setEllipsize(TextUtils.TruncateAt.END);
		texts.addView(name);
		texts.addView(Ui.line(this, "", 14, Ui.DIM));
		texts.setPadding(Ui.dp(this, 12), 0, 0, 0);
		row.addView(texts, Ui.size(0, Ui.WRAP, 1));
		ImageButton menu = Ui.button(this, R.drawable.ic_more, "Options", 48, () -> {});
		menu.setOnClickListener(view -> {
			int position = (int) view.getTag();
			SongMenu.show(this, rows.get(position).title, menu(position));
		});
		// Otherwise the row itself can't be tapped
		menu.setFocusable(false);
		row.addView(menu);
		return row;
	}
}
