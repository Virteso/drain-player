package com.infesto.drain.settings;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputFilter;
import android.text.InputType;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import com.infesto.drain.player.Player;
import com.infesto.drain.ui.ListScreen;
import com.infesto.drain.ui.Ui;

/** The settings, and what this device's hardware decodes. */
public final class SettingsActivity extends Activity {
	private static final String SOFTWARE = "Software";

	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);
		LinearLayout column = Ui.column(this);
		column.addView(toggle("Album art", "Show covers in the player and lists", Prefs.ART, () -> Player.get(this).reloadTrack()));
		column.addView(toggle("Tapping a song or video clears the queue", "When off, it is added to the queue and played right away", Prefs.TAP_CLEARS, null));
		column.addView(toggle("Resume position", "Continue the last track where it stopped", Prefs.RESUME, null));
		column.addView(toggle("Video history", "Continue videos where they were stopped, and list them in the library", Prefs.HISTORY, null));
		column.addView(toggle("Save power on video sound", "Play it separately on the audio DSP, if that can decode it. Turn off if sound and picture don't match", Prefs.SPLIT, null));
		column.addView(tapSeek());
		column.addView(toggle("Hide hidden files", "Leave out files and folders whose name starts with a dot in the library's files", Prefs.HIDE, () -> ListScreen.askForHidden(this)));
		column.addView(subtitleStyle());
		column.addView(toggle("Black background", "Saves power on OLED screens", Prefs.BLACK, () -> Ui.applyBackground(this)));

		TextView section = Ui.text(this, "Hardware decoding", 16, Ui.accent(this));
		Ui.pad(section, 20, 16);
		column.addView(section);
		TextView note = Ui.text(this, "Used automatically for these formats on the current output. "
			+ "Songs under a minute usually still decode in software.", 14, Ui.DIM);
		Ui.pad(note, 20, 4);
		column.addView(note);
		column.addView(format("MP3", MediaFormat.MIMETYPE_AUDIO_MPEG, AudioFormat.ENCODING_MP3, 44100));
		column.addView(format("AAC", MediaFormat.MIMETYPE_AUDIO_AAC, AudioFormat.ENCODING_AAC_LC, 44100));
		column.addView(format("Opus", MediaFormat.MIMETYPE_AUDIO_OPUS, AudioFormat.ENCODING_OPUS, 48000));
		column.addView(format("Vorbis", MediaFormat.MIMETYPE_AUDIO_VORBIS, 0, 0));
		column.addView(format("FLAC", MediaFormat.MIMETYPE_AUDIO_FLAC, 0, 0));
		column.addView(format("H.264 video", MediaFormat.MIMETYPE_VIDEO_AVC, 0, 0));
		column.addView(format("H.265 video", MediaFormat.MIMETYPE_VIDEO_HEVC, 0, 0));
		column.addView(format("VP9 video", MediaFormat.MIMETYPE_VIDEO_VP9, 0, 0));
		column.addView(format("AV1 video", MediaFormat.MIMETYPE_VIDEO_AV1, 0, 0));

		ScrollView scroll = new ScrollView(this);
		scroll.addView(column);
		LinearLayout root = Ui.column(this);
		root.addView(Ui.titleBar(this, Ui.line(this, "Settings", 20, Ui.TEXT), this::finish));
		Ui.fill(root, scroll);
		Ui.show(this, root);
	}

	/** An on/off setting, saved right away. */
	private LinearLayout toggle(String label, String description, String key, Runnable onChange) {
		Switch toggle = new Switch(this);
		toggle.setChecked(Prefs.isOn(this, key));
		toggle.setContentDescription(label);
		toggle.setOnCheckedChangeListener((view, on) -> {
			Prefs.get(this).edit().putBoolean(key, on).apply();
			if (onChange != null) onChange.run();
		});
		LinearLayout row = Ui.row(this);
		Ui.clickable(row, toggle::toggle);
		Ui.pad(row, 20, 14);
		Ui.fill(row, texts(label, description));
		row.addView(toggle);
		return row;
	}

	/** How far double tapping a video seeks. */
	private LinearLayout tapSeek() {
		TextView value = Ui.text(this, Prefs.tapSeek(this) + " s", 16, Ui.accent(this));
		LinearLayout row = Ui.row(this);
		Ui.pad(row, 20, 14);
		Ui.fill(row, texts("Double tap to seek", "How far a double tap on a video's left or right half goes"));
		row.addView(value);
		Ui.clickable(row, () -> {
			int seconds = Prefs.tapSeek(this);
			String[] labels = {"5 seconds", "10 seconds", seconds == 5 || seconds == 10 ? "Custom" : "Custom (" + seconds + " seconds)"};
			new AlertDialog.Builder(this)
				.setTitle("Double tap to seek")
				.setSingleChoiceItems(labels, seconds == 5 ? 0 : seconds == 10 ? 1 : 2, (dialog, which) -> {
					dialog.dismiss();
					if (which == 2) askTapSeek(value);
					else setTapSeek(value, which == 0 ? 5 : 10);
				})
				.show();
		});
		return row;
	}

	private void setTapSeek(TextView value, int seconds) {
		Prefs.get(this).edit().putInt(Prefs.TAP_SEEK, seconds).apply();
		value.setText(seconds + " s");
	}

	private void askTapSeek(TextView value) {
		EditText input = new EditText(this);
		input.setInputType(InputType.TYPE_CLASS_NUMBER);
		input.setFilters(new InputFilter[] {new InputFilter.LengthFilter(3)});
		input.setHint("Seconds");
		FrameLayout frame = new FrameLayout(this);
		Ui.pad(frame, 20, 8);
		frame.addView(input);
		AlertDialog dialog = new AlertDialog.Builder(this)
			.setTitle("Seconds to seek")
			.setView(frame)
			.setNegativeButton("Cancel", null)
			.setPositiveButton("OK", (d, which) -> {
				String typed = input.getText().toString();
				if (!typed.isEmpty() && Integer.parseInt(typed) > 0) setTapSeek(value, Integer.parseInt(typed));
			})
			.create();
		dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
		dialog.show();
		input.requestFocus();
	}

	/** Leads to Android's settings for how subtitles look. */
	private LinearLayout subtitleStyle() {
		LinearLayout row = texts("Subtitle style", "Size, colors and language, in Android's caption settings");
		Ui.pad(row, 20, 14);
		Ui.clickable(row, () -> startActivity(new Intent(Settings.ACTION_CAPTIONING_SETTINGS)));
		return row;
	}

	private LinearLayout texts(String label, String description) {
		LinearLayout texts = Ui.column(this);
		texts.addView(Ui.text(this, label, 16, Ui.TEXT));
		texts.addView(Ui.text(this, description, 14, Ui.DIM));
		return texts;
	}

	/** How a format is decoded; encoding 0 is for those Android has no offload constant for. */
	private LinearLayout format(String name, String mime, int encoding, int rate) {
		LinearLayout row = Ui.row(this);
		Ui.pad(row, 20, 10);
		Ui.fill(row, Ui.text(this, name, 16, Ui.TEXT));
		TextView value = Ui.text(this, "", 16, Ui.DIM);
		row.addView(value);
		// Asking the system takes a moment
		Ui.inBackground(this, () -> decoder(mime, encoding, rate), how -> {
			value.setText(how);
			if (!how.equals(SOFTWARE)) value.setTextColor(Ui.accent(this));
		});
		return row;
	}

	private static String decoder(String mime, int encoding, int rate) {
		boolean offload = encoding != 0 && AudioManager.isOffloadedPlaybackSupported(new AudioFormat.Builder()
			.setEncoding(encoding)
			.setSampleRate(rate)
			.setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
			.build(), Player.MUSIC);
		return offload ? "Audio DSP" : hasHardwareCodec(mime) ? "Hardware codec" : SOFTWARE;
	}

	private static boolean hasHardwareCodec(String mime) {
		for (MediaCodecInfo codec : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
			if (codec.isEncoder() || !codec.isHardwareAccelerated()) continue;
			for (String type : codec.getSupportedTypes()) if (type.equalsIgnoreCase(mime)) return true;
		}
		return false;
	}
}
