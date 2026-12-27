# Drain Player
A tiny Android music player (Android 11+): plain Java on the framework, no libraries.

- **Player**: album art, seeking, shuffle and repeat, gapless playback, media notification and headset buttons
- **Library**: tabs for all songs, folders, artists, albums, genres, playlists and files, sorted by name, last change or duration
- **Queue**: what plays next. Tapping a song plays just that one, and clears the queue or is added to it (a setting); any song can be added from its ⋮ menu, and the queue saved as a playlist
- **Playlists**: choose them in the ⋮ menu of a song, group, file or folder. Songs are found again after their files are moved or renamed
- **Selecting**: hold a row in any list to select several, then play, queue or add them together
- **Settings**: a few switches, and which formats this device decodes in hardware

Decoding is done by Android's `MediaPlayer`, which sends the compressed music straight to the audio DSP
when the device supports the format, and falls back to a codec otherwise.

Build with `./gradlew assembleRelease` (unsigned unless a signing key is configured) or `./gradlew installDebug`.
