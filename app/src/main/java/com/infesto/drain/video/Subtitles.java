package com.infesto.drain.video;

import android.content.Context;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.FileUtils;
import android.os.ParcelFileDescriptor;

import com.infesto.drain.media.MediaFiles;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** One choice of subtitles for a video: a file (srt, vtt, ass, ssa), or a track in the video. Reads the disk: not for the main thread. */
public abstract class Subtitles {

	/** A text shown for a while, from start until just before end (ms). */
	static final class Cue {
		final long start;
		final long end;
		/** With HTML tags for its style. */
		final String text;
		/** At the top of the screen instead of the bottom. */
		final boolean top;

		Cue(long start, long end, String text, boolean top) {
			this.start = start;
			this.end = end;
			this.text = text;
			this.top = top;
		}
	}

	private static final Pattern TIMES = Pattern.compile("([\\d:]+[.,]\\d+)\\s*-->\\s*([\\d:]+[.,]\\d+)");
	/** Codes of the ass format, which are also used in srt files. */
	private static final Pattern TOP = Pattern.compile("\\{[^}]*\\\\an[789]");
	private static final Pattern DRAWING = Pattern.compile("\\{[^}]*\\\\p[1-9]");

	/** Shown to choose from. */
	final String label;
	/** A language code; empty if unknown. */
	final String language;

	Subtitles(String label, String language) {
		this.label = label;
		this.language = language;
	}

	/** The cues, sorted by start. */
	abstract List<Cue> read(Context context) throws IOException;

	// --- Finding them ---

	/** The files next to a video named like Movie.srt, Movie.en.srt or Movie-en.srt. */
	public static List<File> files(String video) {
		List<File> found = new ArrayList<>();
		File[] files = new File(video).getParentFile().listFiles((folder, name) -> name.matches("(?i).*\\.(srt|vtt|ass|ssa)"));
		if (files == null) return found;
		for (File file : files) if (isSuffix(suffix(file, video))) found.add(file);
		found.sort(null);
		return found;
	}

	/** What follows the video's name in that of a file, or "-" if it doesn't start with it. */
	private static String suffix(File file, String video) {
		String name = MediaFiles.title(file.getPath()), title = MediaFiles.title(video);
		return name.startsWith(title) ? name.substring(title.length()) : "-";
	}

	/** The subtitles of a video: files next to it first, then its own tracks. */
	static List<Subtitles> of(Context context, String video) {
		List<Subtitles> found = new ArrayList<>();
		if (MediaFiles.isFile(video)) {
			for (File file : files(video)) found.add(file(Uri.fromFile(file), file.getName(), language(suffix(file, video))));
		}
		try (ParcelFileDescriptor file = MediaFiles.open(context, video)) {
			if (!Matroska.addTracks(file, video, found)) addTracks(file, video, found);
		} catch (IOException | RuntimeException e) {
			// Not readable: without its tracks
		}
		return found;
	}

	/** Whether this can follow the video's name: anything after a dot, but after a dash only a language, as Movie-2 is another video. */
	private static boolean isSuffix(String rest) {
		return rest.isEmpty() || rest.startsWith(".") || rest.matches("-[A-Za-z]{2,3}([.-].*)?")
			|| rest.startsWith("-") && !language(rest.split("[.-]", 3)[1]).isEmpty();
	}

	/** The code of the first language in a part of a file name, like .en.forced, -eng or -English; empty if there's none. */
	private static String language(String name) {
		for (String part : name.split("[.-]")) {
			if (part.isEmpty()) continue;
			for (String code : Locale.getISOLanguages()) {
				if (part.equalsIgnoreCase(code) || part.equalsIgnoreCase(iso(code))
					|| part.equalsIgnoreCase(Locale.forLanguageTag(code).getDisplayLanguage(Locale.ENGLISH))) return code;
			}
		}
		return "";
	}

	/** The one to show by itself: in the wanted language if there is, and rather a file than a track. */
	static Subtitles best(List<Subtitles> choices, Locale wanted) {
		Subtitles best = null;
		for (Subtitles choice : choices) if (best == null || choice.score(wanted) > best.score(wanted)) best = choice;
		return best;
	}

	private int score(Locale wanted) {
		// Tracks named like this only translate signs in the picture
		String name = label.toLowerCase(Locale.ROOT);
		int partial = name.contains("forced") || name.contains("signs") ? 1 : 0;
		return (iso(language).equals(iso(wanted.getLanguage())) ? 2 : 0) - partial;
	}

	/** Three letters, however the language is given. */
	private static String iso(String language) {
		try {
			return Locale.forLanguageTag(language).getISO3Language();
		} catch (RuntimeException e) {
			return language;
		}
	}

	/** Like "English · Signs". */
	static String label(String language, String name) {
		String shown = language.isEmpty() || language.equals("und") ? "" : Locale.forLanguageTag(language).getDisplayLanguage();
		return shown.isEmpty() ? name.isEmpty() ? "Unknown language" : name : name.isEmpty() ? shown : shown + " · " + name;
	}

	// --- Files ---

	static Subtitles file(Uri uri, String label, String language) {
		return new Subtitles(label, language) {
			@Override
			List<Cue> read(Context context) throws IOException {
				try (InputStream in = context.getContentResolver().openInputStream(uri)) {
					ByteArrayOutputStream bytes = new ByteArrayOutputStream();
					FileUtils.copy(in, bytes);
					return parse(decode(bytes.toByteArray()));
				}
			}
		};
	}

	private static String decode(byte[] bytes) {
		int first = bytes.length < 2 ? 0 : (bytes[0] & 0xFF) << 8 | bytes[1] & 0xFF;
		if (first == 0xFEFF || first == 0xFFFE) return new String(bytes, StandardCharsets.UTF_16);
		try {
			return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
		} catch (CharacterCodingException e) {
			return new String(bytes, Charset.forName("windows-1252"));
		}
	}

	private static List<Cue> parse(String content) {
		List<Cue> cues = new ArrayList<>();
		String[] lines = content.split("\r\n|\r|\n");
		for (int i = 0; i < lines.length; i++) {
			if (lines[i].startsWith("Dialogue:")) {
				// Layer, start, end, style, name, 3 margins, effect, text
				String[] fields = lines[i].split(",", 10);
				if (fields.length == 10) add(cues, time(fields[1]), time(fields[2]), fields[9]);
				continue;
			}
			Matcher times = TIMES.matcher(lines[i]);
			if (!times.find()) continue;
			StringBuilder text = new StringBuilder();
			while (i + 1 < lines.length && !lines[i + 1].isBlank()) text.append(lines[++i]).append('\n');
			add(cues, time(times.group(1)), time(times.group(2)), text.toString());
		}
		sort(cues);
		return cues;
	}

	/** Like 1:02:03.45 or 02:03,456. */
	private static long time(String time) {
		double seconds = 0;
		for (String part : time.trim().replace(',', '.').split(":")) seconds = seconds * 60 + Double.parseDouble(part);
		return Math.round(seconds * 1000);
	}

	static void sort(List<Cue> cues) {
		// Those with the same start stay in their order
		cues.sort(Comparator.comparingLong(cue -> cue.start));
	}

	/** Adds a cue with srt, vtt or ass text, if anything of it can be shown. */
	static void add(List<Cue> cues, long start, long end, String text) {
		if (DRAWING.matcher(text).find()) return;
		String shown = text.replaceAll("\\{[^}]*\\\\([ib])1[^}]*\\}", "<$1>")
			.replaceAll("\\{[^}]*\\\\([ib])0[^}]*\\}", "</$1>")
			.replaceAll("\\{[^}]*\\}", "")
			.replace("\\N", "\n").replace("\\n", " ").replace("\\h", " ")
			.trim().replace("\n", "<br>");
		if (!shown.isEmpty() && end > start) cues.add(new Cue(start, end, shown, TOP.matcher(text).find()));
	}

	// --- Tracks in mp4 files ---

	private static void addTracks(ParcelFileDescriptor file, String video, List<Subtitles> found) throws IOException {
		MediaExtractor extractor = new MediaExtractor();
		try {
			extractor.setDataSource(file.getFileDescriptor());
			for (int i = 0; i < extractor.getTrackCount(); i++) {
				MediaFormat format = extractor.getTrackFormat(i);
				if ("text/3gpp-tt".equals(format.getString(MediaFormat.KEY_MIME))) {
					String language = format.getString(MediaFormat.KEY_LANGUAGE, "");
					found.add(track(video, i, label(language, ""), language));
				}
			}
		} finally {
			extractor.release();
		}
	}

	private static Subtitles track(String video, int index, String label, String language) {
		return new Subtitles(label, language) {
			@Override
			List<Cue> read(Context context) throws IOException {
				List<Cue> cues = new ArrayList<>();
				MediaExtractor extractor = new MediaExtractor();
				try (ParcelFileDescriptor file = MediaFiles.open(context, video)) {
					extractor.setDataSource(file.getFileDescriptor());
					extractor.selectTrack(index);
					ByteBuffer sample = ByteBuffer.allocate(1 << 16);
					String text = "";
					long start = 0;
					// Each sample replaces the one before; an empty one is a pause
					while (extractor.readSampleData(sample, 0) >= 2) {
						long time = extractor.getSampleTime() / 1000;
						add(cues, start, time, text);
						int length = Math.min(sample.getShort(0) & 0xFFFF, sample.capacity() - 2);
						text = new String(sample.array(), 2, length, StandardCharsets.UTF_8);
						start = time;
						if (!extractor.advance()) break;
					}
					add(cues, start, Long.MAX_VALUE, text);
				} finally {
					extractor.release();
				}
				return cues;
			}
		};
	}
}
