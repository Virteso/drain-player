package com.infesto.drain.player;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.MediaDataSource;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import com.infesto.drain.media.MediaFiles;
import com.infesto.drain.video.Matroska;

import java.io.FileInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * A video file that looks like it only has sound, or only pictures. The system never leaves decoding the
 * sound to the audio DSP when it also sees the pictures.
 *
 * Only a few bytes are changed while reading, in the description of the other tracks, so that the system
 * ignores them. Works for mkv, webm and mp4 files.
 */
final class SplitSource extends MediaDataSource {
	/** The system decodes shorter sounds itself (µs). */
	private static final long OFFLOAD_MIN = 60_000_000;

	private final ParcelFileDescriptor descriptor;
	private final FileChannel file;
	private final long size;
	/** The changed bytes, by their position. */
	private final Map<Long, Byte> changed = new HashMap<>();
	private final boolean sound;
	/** Whether there are tracks of the kept kind. */
	private boolean found;

	private SplitSource(ParcelFileDescriptor descriptor, boolean sound) throws IOException {
		this.sound = sound;
		this.descriptor = descriptor;
		file = new FileInputStream(descriptor.getFileDescriptor()).getChannel();
		size = file.size();
	}

	/** Whether the audio DSP can decode the sound of a video on the current output. */
	static boolean isOffloadable(Context context, String path) {
		MediaExtractor extractor = new MediaExtractor();
		try {
			if (MediaFiles.isFile(path)) extractor.setDataSource(path);
			else extractor.setDataSource(context, Uri.parse(path), null);
			for (int i = 0; i < extractor.getTrackCount(); i++) {
				MediaFormat format = extractor.getTrackFormat(i);
				String type = format.getString(MediaFormat.KEY_MIME);
				if (!type.startsWith("audio/")) continue;
				// The first one is played
				int encoding = type.equals(MediaFormat.MIMETYPE_AUDIO_AAC) ? AudioFormat.ENCODING_AAC_LC
					: type.equals(MediaFormat.MIMETYPE_AUDIO_MPEG) ? AudioFormat.ENCODING_MP3
					: type.equals(MediaFormat.MIMETYPE_AUDIO_OPUS) ? AudioFormat.ENCODING_OPUS : AudioFormat.ENCODING_DEFAULT;
				int channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
				return channels <= 2 && format.getLong(MediaFormat.KEY_DURATION) >= OFFLOAD_MIN
					&& AudioManager.isOffloadedPlaybackSupported(new AudioFormat.Builder()
						.setEncoding(encoding)
						.setSampleRate(format.getInteger(MediaFormat.KEY_SAMPLE_RATE))
						.setChannelMask(channels == 1 ? AudioFormat.CHANNEL_OUT_MONO : AudioFormat.CHANNEL_OUT_STEREO)
						.build(), Player.MUSIC);
			}
		} catch (IOException | RuntimeException e) {
			// Not readable, or something is missing
		} finally {
			extractor.release();
		}
		return false;
	}

	/** Only the sound of a file, or else only its pictures. Returns null if it can't be played this way. */
	static MediaDataSource open(Context context, String path, boolean sound) {
		SplitSource source = null;
		try {
			source = new SplitSource(MediaFiles.open(context, path), sound);
			if (Matroska.visitTracks(source.file, source::addMatroskaTrack)) {
				AacSource aac = sound ? AacSource.open(context, path) : null;
				if (aac != null) {
					source.close();
					return aac;
				}
			} else {
				source.visitBoxes(0, source.size, 0);
			}
			if (source.found && !source.changed.isEmpty()) return source;
		} catch (IOException | RuntimeException e) {
			// Not readable, or another kind of file
		}
		if (source != null) source.close();
		return null;
	}

	private void addMatroskaTrack(int type, long codec) {
		if (type == (sound ? Matroska.AUDIO : Matroska.VIDEO)) found = true;
		// An unknown codec, as the index for seeking belongs to the video track and is lost without it
		else if (type == (sound ? Matroska.VIDEO : Matroska.AUDIO)) changed.put(codec, (byte) 'X');
	}

	/** Goes through the boxes of an mp4 file, down to the kind of each track; track is where the current one starts. */
	private void visitBoxes(long start, long end, long track) throws IOException {
		for (long box = start; box + 8 <= end; ) {
			ByteBuffer header = ByteBuffer.allocate(20);
			file.read(header, box);
			long length = header.getInt(0) & 0xFFFFFFFFL;
			long content = box + 8;
			if (length == 1) {
				length = header.getLong(8);
				content += 8;
			}
			// 0: until the end
			long next = length == 0 ? end : box + length;
			if (next < content) throw new IOException("Not an mp4 file");
			switch (name(header, 4)) {
				case "moov", "mdia" -> visitBoxes(content, next, track);
				case "trak" -> visitBoxes(content, next, box);
				case "hdlr" -> {
					String kind = name(header, 16);
					if (kind.equals(sound ? "soun" : "vide")) found = true;
					if (kind.equals(sound ? "vide" : "soun")) {
						byte[] unused = "free".getBytes(StandardCharsets.US_ASCII);
						for (int i = 0; i < unused.length; i++) changed.put(track + 4 + i, unused[i]);
					}
				}
			}
			box = next;
		}
	}

	private static String name(ByteBuffer header, int position) {
		return new String(header.array(), position, 4, StandardCharsets.US_ASCII);
	}

	@Override
	public int readAt(long position, byte[] buffer, int offset, int length) throws IOException {
		if (length == 0) return 0;
		int count = file.read(ByteBuffer.wrap(buffer, offset, length), position);
		for (Map.Entry<Long, Byte> change : changed.entrySet()) {
			long at = change.getKey() - position;
			if (at >= 0 && at < count) buffer[offset + (int) at] = change.getValue();
		}
		return count;
	}

	@Override
	public long getSize() {
		return size;
	}

	@Override
	public void close() {
		try {
			descriptor.close();
		} catch (IOException e) {
			// Was only read
		}
	}
}
