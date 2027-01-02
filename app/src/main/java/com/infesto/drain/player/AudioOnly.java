package com.infesto.drain.player;

import android.content.Context;
import android.media.MediaDataSource;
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
 * A video file that looks like it only has sound, for playing it without its screen. Otherwise the system
 * still reads the pictures, and never leaves the decoding to the audio DSP.
 *
 * Only a few bytes are changed while reading, in the description of the video track, so that the system
 * ignores it. Works for mkv, webm and mp4 files.
 */
final class AudioOnly extends MediaDataSource {
	private final ParcelFileDescriptor descriptor;
	private final FileChannel file;
	private final long size;
	/** The changed bytes, by their position. */
	private final Map<Long, Byte> changed = new HashMap<>();
	private boolean hasSound;

	private AudioOnly(ParcelFileDescriptor descriptor) throws IOException {
		this.descriptor = descriptor;
		file = new FileInputStream(descriptor.getFileDescriptor()).getChannel();
		size = file.size();
	}

	/** Returns null if the file can't be played this way. */
	static MediaDataSource open(Context context, String path) {
		AudioOnly source = null;
		try {
			source = new AudioOnly(MediaFiles.open(context, path));
			if (Matroska.visitTracks(source.file, source::addMatroskaTrack)) {
				AacSource aac = AacSource.open(context, path);
				if (aac != null) {
					source.close();
					return aac;
				}
			} else {
				source.visitBoxes(0, source.size, 0);
			}
			if (source.hasSound && !source.changed.isEmpty()) return source;
		} catch (IOException | RuntimeException e) {
			// Not readable, or another kind of file
		}
		if (source != null) source.close();
		return null;
	}

	private void addMatroskaTrack(int type, long codec) {
		if (type == Matroska.AUDIO) hasSound = true;
		// An unknown codec, as the index for seeking belongs to the video track and is lost without it
		else if (type == Matroska.VIDEO) changed.put(codec, (byte) 'X');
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
					if (kind.equals("soun")) hasSound = true;
					if (kind.equals("vide")) {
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
