package com.infesto.drain.video;

import android.content.Context;
import android.os.ParcelFileDescriptor;

import com.infesto.drain.media.MediaFiles;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/**
 * Reads the text subtitles in mkv and webm files, which Android doesn't. Such a file is a tree of elements,
 * each with an id, a size and its content. Normally the file has an index of the subtitles, so only
 * a small part of it is read.
 */
public final class Matroska {
	// Element ids
	private static final int EBML = 0x1A45DFA3;
	private static final int SEGMENT = 0x18538067;
	private static final int INFO = 0x1549A966;
	private static final int TIME_SCALE = 0x2AD7B1;
	private static final int TRACKS = 0x1654AE6B;
	private static final int TRACK = 0xAE;
	private static final int TRACK_NUMBER = 0xD7;
	private static final int TRACK_TYPE = 0x83;
	private static final int TRACK_CODEC = 0x86;
	private static final int TRACK_NAME = 0x536E;
	private static final int TRACK_LANGUAGE = 0x22B59C;
	private static final int TRACK_LANGUAGE_TAG = 0x22B59D;
	private static final int ENCODINGS = 0x6D80;
	private static final int ENCODING = 0x6240;
	private static final int COMPRESSION = 0x5034;
	private static final int COMPRESSION_KIND = 0x4254;
	private static final int CLUSTER = 0x1F43B675;
	private static final int CLUSTER_TIME = 0xE7;
	private static final int SIMPLE_BLOCK = 0xA3;
	private static final int BLOCK_GROUP = 0xA0;
	private static final int BLOCK = 0xA1;
	private static final int BLOCK_DURATION = 0x9B;
	private static final int CUES = 0x1C53BB6B;
	private static final int CUE = 0xBB;
	private static final int CUE_POSITIONS = 0xB7;
	private static final int CUE_TRACK = 0xF7;
	private static final int CUE_CLUSTER = 0xF1;
	private static final int CUE_OFFSET = 0xF0;

	// Track types
	public static final int VIDEO = 1;
	public static final int AUDIO = 2;

	/** For blocks without a duration (ms). */
	private static final int DEFAULT_DURATION = 4000;
	/** A bigger text (bytes) is an error. */
	private static final int MAX_TEXT = 1 << 20;

	public interface TrackVisitor {
		/** Gets the type of a track, and where the name of its codec is. */
		void visit(int type, long codec);
	}

	private interface Visitor {
		/** Gets an element's content, from start to end. Returns whether to go on with the next one. */
		boolean visit(int id, long start, long end) throws IOException;
	}

	private final FileChannel file;
	private final long length;
	private final ByteBuffer buffer = ByteBuffer.allocate(4096);
	/** Where the buffer's content is in the file. */
	private long buffered;
	/** The next byte to read. */
	private long position;

	/** Nanoseconds per unit of time. */
	private long timeScale = 1_000_000;

	private Matroska(FileChannel file) throws IOException {
		this.file = file;
		length = file.size();
		buffer.limit(0);
	}

	/** Adds the subtitle tracks of a video. Returns false if it's another kind of file. */
	static boolean addTracks(ParcelFileDescriptor file, String video, List<Subtitles> found) throws IOException {
		// The descriptor is closed by the caller
		Matroska matroska = new Matroska(new FileInputStream(file.getFileDescriptor()).getChannel());
		return matroska.tracks((id, start, end) -> {
			matroska.addTrack(video, start, end, found);
			return true;
		});
	}

	/** Visits all tracks. Returns false if it's another kind of file. */
	public static boolean visitTracks(FileChannel file, TrackVisitor visitor) throws IOException {
		Matroska matroska = new Matroska(file);
		return matroska.tracks((id, start, end) -> {
			long[] values = {0, 0};
			matroska.children(start, end, (part, from, to) -> {
				if (part == TRACK_TYPE) values[0] = matroska.number(from, to);
				else if (part == TRACK_CODEC) values[1] = from;
				return true;
			});
			visitor.visit((int) values[0], values[1]);
			return true;
		});
	}

	private boolean tracks(Visitor visitor) throws IOException {
		if (length < 4 || number(4) != EBML) return false;
		segment((id, start, end) -> {
			if (id != TRACKS) return true;
			children(start, end, (track, from, to) -> track != TRACK || visitor.visit(track, from, to));
			return false;
		});
		return true;
	}

	private void addTrack(String video, long start, long end, List<Subtitles> found) throws IOException {
		Map<Integer, String> texts = new HashMap<>();
		long[] number = {0};
		// Compressed with zlib unless it says otherwise
		boolean[] compressed = {false};
		children(start, end, (id, from, to) -> {
			if (id == TRACK_NUMBER) number[0] = number(from, to);
			else if (id == TRACK_CODEC || id == TRACK_NAME || id == TRACK_LANGUAGE || id == TRACK_LANGUAGE_TAG) texts.put(id, text(from, to));
			else if (id == ENCODINGS || id == ENCODING) return visitInside(from, to, compressed);
			return true;
		});
		String codec = texts.getOrDefault(TRACK_CODEC, "");
		// Not the ones that are pictures
		if (!codec.startsWith("S_TEXT/") && !codec.equals("S_ASS") && !codec.equals("S_SSA")) return;
		String language = texts.getOrDefault(TRACK_LANGUAGE_TAG, texts.getOrDefault(TRACK_LANGUAGE, "eng"));
		boolean styled = codec.endsWith("ASS") || codec.endsWith("SSA");
		found.add(new Subtitles(Subtitles.label(language, texts.getOrDefault(TRACK_NAME, "")), language) {
			@Override
			List<Cue> read(Context context) throws IOException {
				try (ParcelFileDescriptor descriptor = MediaFiles.open(context, video)) {
					return new Matroska(new FileInputStream(descriptor.getFileDescriptor()).getChannel()).cues(number[0], compressed[0], styled);
				}
			}
		});
	}

	private boolean visitInside(long start, long end, boolean[] compressed) throws IOException {
		children(start, end, (id, from, to) -> {
			if (id == ENCODING) return visitInside(from, to, compressed);
			if (id == COMPRESSION) {
				compressed[0] = true;
				children(from, to, (kind, kindFrom, kindTo) -> {
					if (kind == COMPRESSION_KIND) compressed[0] = number(kindFrom, kindTo) == 0;
					return true;
				});
			}
			return true;
		});
		return true;
	}

	private List<Subtitles.Cue> cues(long track, boolean compressed, boolean styled) throws IOException {
		// By where their element starts
		Map<Long, long[]> clusters = new HashMap<>();
		Set<Long> withTrack = new LinkedHashSet<>();
		List<long[]> index = new ArrayList<>();
		segment((id, start, end) -> {
			if (id == INFO) {
				children(start, end, (info, from, to) -> {
					if (info == TIME_SCALE) timeScale = number(from, to);
					return true;
				});
			} else if (id == CLUSTER) {
				clusters.put(element, new long[] {start, end});
			} else if (id == CUES) {
				children(start, end, (cue, cueStart, cueEnd) -> {
					if (cue != CUE) return true;
					children(cueStart, cueEnd, (positions, from, to) -> {
						if (positions == CUE_POSITIONS) addIndexed(track, from, to, index);
						return true;
					});
					return true;
				});
			}
			return true;
		});

		List<Subtitles.Cue> cues = new ArrayList<>();
		Map<Long, Long> times = new HashMap<>();
		for (long[] indexed : index) {
			long[] cluster = clusters.get(segmentStart + indexed[0]);
			if (cluster == null) continue;
			if (indexed[1] < 0) {
				withTrack.add(segmentStart + indexed[0]);
				continue;
			}
			Long time = times.get(cluster[0]);
			if (time == null) times.put(cluster[0], time = clusterTime(cluster));
			long clusterTime = time;
			children(cluster[0] + indexed[1], cluster[1], (id, start, end) -> {
				addBlock(id, start, end, clusterTime, track, compressed, styled, cues);
				return false;
			});
		}
		// Without an index all of the video has to be searched
		for (long start : index.isEmpty() ? clusters.keySet() : withTrack) {
			long[] cluster = clusters.get(start);
			long time = clusterTime(cluster);
			children(cluster[0], cluster[1], (id, from, to) -> {
				addBlock(id, from, to, time, track, compressed, styled, cues);
				return true;
			});
		}
		Subtitles.sort(cues);
		return cues;
	}

	/** Adds {cluster, offset in it or -1}, both relative as in the file. */
	private void addIndexed(long track, long start, long end, List<long[]> index) throws IOException {
		long[] values = {0, 0, -1};
		children(start, end, (id, from, to) -> {
			if (id == CUE_TRACK) values[0] = number(from, to);
			else if (id == CUE_CLUSTER) values[1] = number(from, to);
			else if (id == CUE_OFFSET) values[2] = number(from, to);
			return true;
		});
		if (values[0] == track) index.add(new long[] {values[1], values[2]});
	}

	private long clusterTime(long[] cluster) throws IOException {
		long[] time = {0};
		children(cluster[0], cluster[1], (id, start, end) -> {
			if (id == CLUSTER_TIME) time[0] = number(start, end);
			return id != CLUSTER_TIME;
		});
		return time[0];
	}

	private void addBlock(int id, long start, long end, long clusterTime, long track, boolean compressed, boolean styled, List<Subtitles.Cue> cues) throws IOException {
		long[] block = {start, end, -1};
		if (id == BLOCK_GROUP) {
			children(start, end, (part, from, to) -> {
				if (part == BLOCK) {
					block[0] = from;
					block[1] = to;
				} else if (part == BLOCK_DURATION) {
					block[2] = number(from, to);
				}
				return true;
			});
		} else if (id != SIMPLE_BLOCK) {
			return;
		}
		position = block[0];
		if (size() != track) return;
		long from = (clusterTime + (short) number(2)) * timeScale / 1_000_000;
		position++; // flags
		byte[] bytes = bytes(position, block[1]);
		if (compressed) bytes = inflate(bytes);
		String text = new String(bytes, StandardCharsets.UTF_8);
		if (styled) {
			// Number, layer, style, name, 3 margins, effect, text
			String[] fields = text.split(",", 9);
			text = fields[fields.length - 1];
		}
		Subtitles.add(cues, from, from + (block[2] < 0 ? DEFAULT_DURATION : block[2] * timeScale / 1_000_000), text.replace("\r", ""));
	}

	private static byte[] inflate(byte[] bytes) throws IOException {
		Inflater inflater = new Inflater();
		inflater.setInput(bytes);
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		byte[] part = new byte[1024];
		try {
			for (int count = inflater.inflate(part); count > 0 && out.size() < MAX_TEXT; count = inflater.inflate(part)) out.write(part, 0, count);
		} catch (DataFormatException e) {
			throw new IOException(e);
		} finally {
			inflater.end();
		}
		return out.toByteArray();
	}

	// --- Elements ---

	/** Where the content of the segment, which has everything, starts. */
	private long segmentStart;
	/** Where the last visited element itself starts. */
	private long element;

	/** Visits the elements in the segment. */
	private void segment(Visitor visitor) throws IOException {
		children(0, length, (id, start, end) -> {
			if (id != SEGMENT) return true;
			segmentStart = start;
			children(start, end, visitor);
			return false;
		});
	}

	private void children(long start, long end, Visitor visitor) throws IOException {
		long next = start;
		while (next < end) {
			position = next;
			element = next;
			// The number of leading zeros is how many bytes follow the first
			int id = (int) number(Integer.numberOfLeadingZeros(peek()) - 23);
			long size = size();
			long from = position;
			// Streams are written without knowing the size
			next = size < 0 || size > end - from ? end : from + size;
			if (!visitor.visit(id, from, next)) return;
		}
	}

	/** A number with its own length before it; -1 if it's unknown. */
	private long size() throws IOException {
		int bytes = Integer.numberOfLeadingZeros(peek()) - 23;
		if (bytes > 8) throw new IOException("Not an element");
		long mask = (1L << 7 * bytes) - 1;
		long size = number(bytes) & mask;
		return size == mask ? -1 : size;
	}

	private long number(long start, long end) throws IOException {
		position = start;
		return number((int) Math.min(8, end - start));
	}

	/** Reads a number of this many bytes. */
	private long number(int bytes) throws IOException {
		long number = 0;
		for (int i = 0; i < bytes; i++) {
			number = number << 8 | peek();
			position++;
		}
		return number;
	}

	private int peek() throws IOException {
		if (position < buffered || position >= buffered + buffer.limit()) {
			buffer.clear();
			int count = file.read(buffer, position);
			buffer.limit(Math.max(0, count));
			buffered = position;
			if (count <= 0) throw new EOFException();
		}
		return buffer.get((int) (position - buffered)) & 0xFF;
	}

	private byte[] bytes(long start, long end) throws IOException {
		if (end < start || end - start > MAX_TEXT) throw new IOException("Not a text");
		ByteBuffer bytes = ByteBuffer.allocate((int) (end - start));
		while (bytes.hasRemaining()) if (file.read(bytes, start + bytes.position()) < 0) throw new EOFException();
		return bytes.array();
	}

	private String text(long start, long end) throws IOException {
		// Some are padded with zeros
		return new String(bytes(start, end), StandardCharsets.UTF_8).replace("\0", "");
	}
}
