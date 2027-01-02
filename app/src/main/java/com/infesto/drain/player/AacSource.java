package com.infesto.drain.player;

import android.content.Context;
import android.media.MediaDataSource;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;

import com.infesto.drain.media.MediaFiles;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/**
 * The AAC sound of an mkv file as an mp4 file. Android doesn't tell which kind of AAC an mkv file has, and
 * so never leaves its decoding to the audio DSP.
 *
 * The mp4 file is only made up while it's read. It consists of parts with the same number of frames, which
 * all have the space for the biggest possible frames: so it's known where each part is without reading
 * the others.
 */
final class AacSource extends MediaDataSource {
	/** The fewest frames in a part: about 0.2 s, as seeking goes to the start of a part. */
	private static final int MIN_FRAMES = 8;
	/** The most parts an mp4 file can have. */
	private static final int MAX_PARTS = 0xFFFF;
	/** Samples in a frame. */
	private static final int SAMPLES = 1024;
	/** The most bytes in a frame, for each channel. */
	private static final int FRAME_SIZE = 768;
	private static final int[] RATES = {96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000, 7350};
	/** Of a picture; needed for sound too. */
	private static final byte[] MATRIX = ints(0x10000, 0, 0, 0, 0x10000, 0, 0, 0, 0x40000000);

	private final MediaExtractor extractor;
	/** Samples per second, before those that HE-AAC adds. */
	private final int rate;
	/** Frames in a part. */
	private final int partFrames;
	/** Bytes before the frames of a part. */
	private final int partHeader;
	private final int partSize;
	private final int parts;
	private final byte[] header;

	/** The last read part. */
	private ByteBuffer part;
	private int partIndex = -1;
	/** The number of the extractor's current frame, counted from the start of the file. */
	private long frame;

	private AacSource(MediaExtractor extractor, MediaFormat format) throws IOException {
		this.extractor = extractor;
		byte[] config = new byte[format.getByteBuffer("csd-0").remaining()];
		format.getByteBuffer("csd-0").get(config);
		// 5 bits for the kind and 4 for the rate
		int kind = (config[0] & 0xFF) >> 3, rateIndex = (config[0] & 7) << 1 | (config[1] & 0xFF) >> 7;
		// AAC-LC and HE-AAC
		if (kind != 2 && kind != 5 && kind != 29 || rateIndex >= RATES.length) throw new IOException("Another kind of AAC");
		rate = RATES[rateIndex];
		int channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
		long frames = Math.max(1, format.getLong(MediaFormat.KEY_DURATION) * rate / 1_000_000 / SAMPLES);
		partFrames = (int) Math.max(MIN_FRAMES, (frames + MAX_PARTS - 1) / MAX_PARTS);
		partHeader = 92 + 4 * partFrames + 8;
		parts = (int) ((frames + partFrames - 1) / partFrames);
		partSize = partHeader + partFrames * FRAME_SIZE * channels;
		header = header(config, channels, frames);
	}

	/** Returns null if the file's sound isn't AAC. */
	static AacSource open(Context context, String path) {
		MediaExtractor extractor = new MediaExtractor();
		try {
			if (MediaFiles.isFile(path)) extractor.setDataSource(path);
			else extractor.setDataSource(context, Uri.parse(path), null);
			for (int i = 0; i < extractor.getTrackCount(); i++) {
				MediaFormat format = extractor.getTrackFormat(i);
				String type = format.getString(MediaFormat.KEY_MIME);
				if (!type.startsWith("audio/")) continue;
				// The first one is played
				if (!type.equals(MediaFormat.MIMETYPE_AUDIO_AAC)) break;
				extractor.selectTrack(i);
				return new AacSource(extractor, format);
			}
		} catch (IOException | RuntimeException e) {
			// Not readable, or something is missing
		}
		extractor.release();
		return null;
	}

	@Override
	public synchronized int readAt(long position, byte[] buffer, int offset, int length) throws IOException {
		if (length == 0) return 0;
		if (position < header.length) {
			int count = Math.min(length, header.length - (int) position);
			System.arraycopy(header, (int) position, buffer, offset, count);
			return count;
		}
		if (position >= getSize()) return -1;
		int index = (int) ((position - header.length) / partSize);
		int start = (int) ((position - header.length) % partSize);
		if (index != partIndex) readPart(index);
		int count = Math.min(length, partSize - start);
		System.arraycopy(part.array(), start, buffer, offset, count);
		return count;
	}

	@Override
	public long getSize() {
		return header.length + (long) parts * partSize;
	}

	@Override
	public synchronized void close() {
		extractor.release();
	}

	private void readPart(int index) {
		long first = (long) index * partFrames;
		if (part == null) part = ByteBuffer.allocate(partSize);
		if (partIndex < 0 || index != partIndex + 1) {
			// Earlier, as it may not be exact
			extractor.seekTo(Math.max(0, time(first) - 1_000_000), MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
			frame = frameAt(extractor.getSampleTime());
		}
		partIndex = index;
		int[] sizes = new int[partFrames];
		int count = 0;
		int end = partHeader;
		while (extractor.getSampleTime() >= 0) {
			// Frames can be stored several at a time, and then all have the time of the first: so they're
			// counted, unless some are missing
			long now = frameAt(extractor.getSampleTime());
			if (now > frame + 1) frame = now;
			if (frame >= first + partFrames) break;
			if (frame >= first) {
				int size = Math.max(0, extractor.readSampleData(part, end));
				sizes[count++] = size;
				end += size;
			}
			frame++;
			extractor.advance();
		}
		byte[] description = box("moof",
			box("mfhd", ints(0, index + 1)),
			box("traf",
				// Positions are from the start of the part
				box("tfhd", ints(0x020000, 1)),
				box("tfdt", ints(0x01000000, (int) (first * SAMPLES >> 32), (int) (first * SAMPLES))),
				// With the position of the first frame, and the size of each
				box("trun", ints(0x000201, count, partHeader), ints(sizes))));
		part.position(0);
		part.put(description).putInt(partSize - description.length).put(name("mdat"));
	}

	/** When a frame starts, in µs. */
	private long time(long frame) {
		return frame * SAMPLES * 1_000_000 / rate;
	}

	private long frameAt(long time) {
		return Math.round(time * (double) rate / SAMPLES / 1_000_000);
	}

	private byte[] header(byte[] config, int channels, long frames) {
		byte[] decoder = join(new byte[] {4, (byte) (15 + config.length), 0x40, 0x15}, new byte[11], new byte[] {5, (byte) config.length}, config);
		byte[] description = join(new byte[] {3, (byte) (3 + decoder.length + 3), 0, 0, 0}, decoder, new byte[] {6, 1, 2});
		int[] index = new int[3 * parts];
		for (int i = 0; i < parts; i++) {
			index[3 * i] = partSize;
			index[3 * i + 1] = (int) Math.min(partFrames, frames - (long) i * partFrames) * SAMPLES;
			// Can be started from
			index[3 * i + 2] = 0x90000000;
		}
		return join(
			box("ftyp", name("isom"), ints(0), name("isom")),
			box("moov",
				box("mvhd", ints(0, 0, 0, rate, 0, 0x10000, 0x01000000, 0, 0), MATRIX, ints(0, 0, 0, 0, 0, 0, 2)),
				box("trak",
					box("tkhd", ints(7, 0, 0, 1, 0, 0, 0, 0, 0, 0x01000000), MATRIX, ints(0, 0)),
					box("mdia",
						box("mdhd", ints(0, 0, 0, rate, 0, 0x55C40000)),
						box("hdlr", ints(0, 0), name("soun"), ints(0, 0, 0), new byte[1]),
						box("minf",
							box("smhd", ints(0, 0)),
							box("dinf", box("dref", ints(0, 1), box("url ", ints(1)))),
							box("stbl",
								box("stsd", ints(0, 1), box("mp4a", ints(0, 1, 0, 0, channels << 16 | 16, 0, rate << 16), box("esds", ints(0), description))),
								box("stts", ints(0, 0)), box("stsc", ints(0, 0)), box("stsz", ints(0, 0, 0)), box("stco", ints(0, 0)))))),
				box("mvex", box("trex", ints(0, 1, 1, SAMPLES, 0, 0)))),
			box("sidx", ints(0, 1, rate, 0, 0, parts), ints(index)));
	}

	private static byte[] box(String name, byte[]... contents) {
		byte[] content = join(contents);
		return join(ints(8 + content.length), name(name), content);
	}

	private static byte[] name(String name) {
		return name.getBytes(StandardCharsets.US_ASCII);
	}

	private static byte[] ints(int... values) {
		ByteBuffer bytes = ByteBuffer.allocate(4 * values.length);
		bytes.asIntBuffer().put(values);
		return bytes.array();
	}

	private static byte[] join(byte[]... parts) {
		ByteArrayOutputStream joined = new ByteArrayOutputStream();
		for (byte[] part : parts) joined.write(part, 0, part.length);
		return joined.toByteArray();
	}
}
