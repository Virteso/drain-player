# Drain Player
A tiny Android music and video player (Android 11+): plain Java on the framework, no libraries.

- **Library**: the main screen. Tabs for music and videos by folder, the video history, artists, albums, genres, playlists and files, sorted by name, last change or duration. Playing a folder follows that order. Files and folders can be moved to the trash or deleted, with their subtitles, and an eye button shows hidden ones; Android asks to allow access to all files for these
- **Player**: album art, seeking, shuffle and repeat, gapless playback, media notification and headset buttons
- **Video**: full screen with the same controls, decoded in hardware. Swiping sideways seeks, faster the further it goes, and double tapping by a few seconds (a setting), and again with each further tap. Pauses when left; its sound can go on from the notification. The sound is left to the audio DSP like music, also while watching, if the device supports the format
- **Subtitles**: srt, vtt and ass files next to the video (`name.srt`, `name.en.srt` or `name-en.srt`) or opened by hand, and the text tracks in mkv and mp4 files. They look as set in Android's caption settings. Lines shown at the same time each keep their own row
- **Opening videos** from file managers and other apps
- **History**: the watched videos. They continue where they were stopped, unless this is turned off
- **Queue**: what plays next. Tapping a song plays just that one, and clears the queue or is added to it (a setting); any song can be added from its ⋮ menu, and the queue saved as a playlist. Songs and videos can be mixed, in playlists too
- **Playlists**: choose them in the ⋮ menu of a song, group, file or folder. Songs are found again after their files are moved or renamed
- **Selecting**: hold a row in any list to select several, then play, queue or add them together
- **Settings**: a few switches, and which formats this device decodes in hardware

Decoding is done by Android's `MediaPlayer`, which sends the compressed music straight to the audio DSP
when the device supports the format, and falls back to a codec otherwise. Video goes from the device's preferred (hardware) codec straight to a
`SurfaceView`, so the app never draws the frames itself.

Build with `./release.sh`, or `./release.sh install` to also install it on the connected device. It signs with the debug key.
