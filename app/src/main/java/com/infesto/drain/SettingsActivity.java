package com.infesto.drain;

import android.app.Activity;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

/** The settings, and what this device's hardware decodes. */
public final class SettingsActivity extends Activity {
	private static final String SOFTWARE = "Software";

	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);
		LinearLayout column = Ui.column(this);
		column.addView(toggle("Album art", "Show covers in the player and lists", Prefs.ART, () -> Player.get(this).reloadTrack()));
		column.addView(toggle("Tapping a song clears the queue", "When off, the song is added to the queue and played right away", Prefs.TAP_CLEARS, null));
		column.addView(toggle("Resume position", "Continue the last track where it stopped", Prefs.RESUME, null));
		column.addView(toggle("Black background", "Saves power on OLED screens", Prefs.BLACK, () -> Ui.applyBackground(this)));

		TextView section = Ui.text(this, "Hardware decoding", 16, Ui.accent(this));
		Ui.pad(section, 20, 16);
		column.addView(section);
		TextView note = Ui.text(this, "Used automatically for these formats on the current output. "
			+ "Tracks under a minute usually still decode in software.", 14, Ui.DIM);
		Ui.pad(note, 20, 4);
		column.addView(note);
		column.addView(format("MP3", MediaFormat.MIMETYPE_AUDIO_MPEG, AudioFormat.ENCODING_MP3, 44100));
		column.addView(format("AAC", MediaFormat.MIMETYPE_AUDIO_AAC, AudioFormat.ENCODING_AAC_LC, 44100));
		column.addView(format("Opus", MediaFormat.MIMETYPE_AUDIO_OPUS, AudioFormat.ENCODING_OPUS, 48000));
		column.addView(format("Vorbis", MediaFormat.MIMETYPE_AUDIO_VORBIS, 0, 0));
		column.addView(format("FLAC", MediaFormat.MIMETYPE_AUDIO_FLAC, 0, 0));

		ScrollView scroll = new ScrollView(this);
		scroll.addView(column);
		LinearLayout root = Ui.column(this);
		root.addView(Ui.titleBar(this, Ui.line(this, "Settings", 20, Ui.TEXT), this::finish));
		root.addView(scroll, Ui.size(Ui.MATCH, 0, 1));
		Ui.show(this, root);
	}

	/** An on/off setting, saved right away. */
	private LinearLayout toggle(String label, String description, String key, Runnable onChange) {
		LinearLayout texts = Ui.column(this);
		texts.addView(Ui.text(this, label, 16, Ui.TEXT));
		texts.addView(Ui.text(this, description, 14, Ui.DIM));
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
		row.addView(texts, Ui.size(0, Ui.WRAP, 1));
		row.addView(toggle);
		return row;
	}

	/** How a format is decoded; encoding 0 is for those Android has no offload constant for. */
	private LinearLayout format(String name, String mime, int encoding, int rate) {
		LinearLayout row = Ui.row(this);
		Ui.pad(row, 20, 10);
		row.addView(Ui.text(this, name, 16, Ui.TEXT), Ui.size(0, Ui.WRAP, 1));
		TextView value = Ui.text(this, "", 16, Ui.DIM);
		row.addView(value);
		// Asking the system takes a moment
		Player.IO.execute(() -> {
			String how = decoder(mime, encoding, rate);
			runOnUiThread(() -> {
				value.setText(how);
				if (!how.equals(SOFTWARE)) value.setTextColor(Ui.accent(this));
			});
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
