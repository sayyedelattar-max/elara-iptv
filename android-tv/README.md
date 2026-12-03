# Elara TV (native Android TV app)

Kotlin + Media3/ExoPlayer, Android 5.0 and newer (built for a PRIMA / Wisdom Share TV on Android 5.1.1).
No web view: video is decoded by the TV's own hardware decoder, the interface is drawn natively.

- Build: GitHub Actions job `android-tv` (artifact `elara-tv-native`), or `gradle assembleRelease` in this folder.
- Playlists: Xtream login or M3U link, stored on the device only.
- Remote: OK on a channel opens the list, Up/Down change channel, Back closes the list / leaves.
