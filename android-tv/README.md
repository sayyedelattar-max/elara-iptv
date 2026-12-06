# Elara TV (native Android TV app)

Kotlin + Media3/ExoPlayer, Android 5.0 and newer (built for a PRIMA / Wisdom Share TV on Android 5.1.1).
No web view: video is decoded by the TV's own decoder, the interface is drawn natively.

- Build: GitHub Actions job `android-tv` (artifact `elara-tv-native`), or `gradle assembleRelease` in this folder.
- Playlists: Xtream login or M3U link, stored on the device only.
- Channel lists work like the Windows app: qualities of one channel merged (4K / FHD / HD), quality categories folded,
  order Provider / A-Z / Mine, categories can be hidden and moved. Provider data is never changed.
- Side pane in Live TV: big picture, name, quality list, optional live preview (Settings > Live preview).
- Look: dark grey glass; tint colour, strength, brightness and glass level in Settings > Appearance.
- Remote: OK keeps its normal meaning everywhere. While watching, Left opens the channel list (changeable in Settings), Right opens options. Long-press OK on a channel or category for its menu.
  Back goes up to the top bar first, then Home, then leaves.
- Settings > About shows picture-loading counts and the last crash, if any.
- Add playlist > Test connection: step-by-step report (DNS, connection, answer) to find why a server does not respond.
- The connection retries by itself: IPv4 address, other DNS (Cloudflare/Google), and without compression.
- Themes: Aurora (default), Midnight, Sunset, Emerald, Rose, or Graphite (grey you tint yourself).
