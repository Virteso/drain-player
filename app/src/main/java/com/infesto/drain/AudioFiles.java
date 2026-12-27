package com.infesto.drain;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Finds folders and audio files. Reads the disk: not for the main thread. */
final class AudioFiles {
	private static final Set<String> EXTENSIONS = Set.of("mp3", "m4a", "m4b", "aac", "flac", "ogg", "oga", "ogx", "opus", "wav", "mka", "amr");

	private AudioFiles() {}

	private static boolean isAudio(String name) {
		return EXTENSIONS.contains(name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT));
	}

	/** File name without the folder and extension. */
	static String title(String path) {
		String name = path.substring(path.lastIndexOf('/') + 1);
		int dot = name.lastIndexOf('.');
		return dot > 0 ? name.substring(0, dot) : name;
	}

	/** Adds the visible subfolders and audio files of folder, each sorted by name. */
	static void list(File folder, List<File> folders, List<File> files) {
		File[] children = folder.listFiles();
		if (children == null) return;
		Arrays.sort(children, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
		for (File child : children) {
			if (child.getName().startsWith(".")) continue;
			// By name first: asking the disk about every file is slow in big folders
			if (isAudio(child.getName())) {
				files.add(child);
			} else if (child.isDirectory()) {
				folders.add(child);
			}
		}
	}

	/** Paths of the audio files in folder, with those of its subfolders after them. */
	static List<String> paths(File folder) {
		List<File> folders = new ArrayList<>();
		List<File> files = new ArrayList<>();
		list(folder, folders, files);
		List<String> paths = new ArrayList<>();
		for (File file : files) paths.add(file.getPath());
		for (File child : folders) paths.addAll(paths(child));
		return paths;
	}
}
