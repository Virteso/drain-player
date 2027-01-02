package com.infesto.drain.playlists;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/** Lists of file paths stored as plain text, one per line (which makes them simple m3u playlists). */
public final class PathList {
	private PathList() {}

	/** Empty when the file is missing or unreadable. */
	public static ArrayList<String> read(File file) {
		try {
			return new ArrayList<>(Files.readAllLines(file.toPath()));
		} catch (IOException e) {
			return new ArrayList<>();
		}
	}

	/** Returns whether it worked. Replaces the file at once, so a failure never leaves half a list. */
	public static boolean write(File file, List<String> paths) {
		File temporary = new File(file.getPath() + ".tmp");
		try {
			Files.write(temporary.toPath(), String.join("\n", paths).getBytes(StandardCharsets.UTF_8));
			return temporary.renameTo(file);
		} catch (IOException e) {
			return false;
		}
	}
}
