# Elara IPTV

An original IPTV player, built to compete with IBO Player and IPTV Smarters Pro.
Windows and Android TV; the Rust core is written to be reused by a native Apple client later.

> The name is a placeholder. "Tally" is also accounting software, so pick a name and run a trademark check before release.

## Stack

| Layer | Choice | Why |
|---|---|---|
| Core | Rust (`crates/tally-core`) | Playlist/EPG parsing, SQLite store, search, Xtream client. Fast, memory-safe, reusable over FFI (UniFFI → Swift). |
| UI | Svelte 5 + TypeScript + Vite (`app/`) | Full design freedom, real Arabic/RTL, testable in a browser. |
| Shell | Tauri 2 (planned) | Small Windows installer, native WebView2. |
| Playback | libmpv (planned) | Hardware decoding, every IPTV codec and container. |

## Status

- `tally-core`: done and tested (20 tests). Benchmark on 100k channels: first 50 rows in 0.5 ms, search 3–10 ms, import ~0.6 s, ~100 MB peak.
- `app/`: full UI prototype on mock data: Home, Live TV (channels, guide, multiview), Movies, Series, Replay, Playlists, Settings, Player, Search. English and Arabic (RTL), keyboard/remote navigation.
- Not yet: Tauri shell, libmpv embedding, real Xtream provider test.

## Run

```
cd app
npm install
npm run dev        # http://localhost:5173
npm run check      # types + i18n key parity
```

```
cargo test --workspace
cargo run --release -p tally-core --example bench
```

## Credentials

Xtream credentials are never stored in the repo. The example importer reads them from environment variables:

```
$env:TALLY_HOST = "http://provider.example"
$env:TALLY_USER = "your-user"
$env:TALLY_PASS = "your-password"
cargo run --release -p tally-core --example xtream_import
```

In the app they will be kept in the Windows Credential Manager. Errors scrub the username and password.

## Design

Graphite background, paper-white text, one accent (changeable), flat procedural poster art with no gradients, condensed display type, IBM Plex Sans / Plex Sans Arabic. Everything is reachable by arrow keys, so it works with a mouse, keyboard or TV-style remote.

## Desktop build

The Windows installer is built by CI (`windows` job) and uploaded as the `tally-windows` artifact on every push to a branch. Download it from the Actions tab, no local Rust toolchain needed.

Local: `cd app && npm install`, then from the repo root `npm exec --prefix app -- tauri build`.

Next: libmpv playback (transparent window with mpv rendering behind the UI), keychain storage for credentials, guide import.

## Android TV

Same app, same Rust core, driven by a TV remote. The APK is built by CI (`android` job, artifact `elara-android-tv`, 64-bit and 32-bit ARM in one file).

**Install on the box:** enable *Developer options → USB / network debugging* on the TV, then from a PC on the same network
`adb connect <tv-ip>:5555` and `adb install -r Elara-IPTV-androidtv.apk` (or copy the APK to a USB stick and open it with a file manager app).

**Local build** (Android Studio SDK + NDK, JDK 17, Rust targets `aarch64-linux-android`, `armv7-linux-androideabi`):

```
cd app && npm ci && npm run build && cd ..
npm exec --prefix app -- tauri android init --ci
node android/patch-android-project.mjs      # TV manifest, banner, loopback-only cleartext, no cloud backup
npm exec --prefix app -- tauri android build --apk --target aarch64 --target armv7
```

What differs from Windows:

| | Windows | Android TV |
|---|---|---|
| Playback | libmpv window or built-in player | built-in player only (the web view's decoders) |
| Saved passwords | Credential Manager | app-private file (`secrets/`), excluded from backups |
| Back button | n/a | closes the top layer, then Home, then "press Back again to exit" |
| Remote | arrow keys | arrows + OK, Back, media keys, channel up/down; arrows leave text boxes |

Known limits: audio formats the TV's web view cannot decode (often AC-3 / E-AC-3) play without sound; an old *Android System WebView* (Chrome < 100) may show plain backgrounds, and the app says so at start. A native Media3/ExoPlayer engine is the planned fix for both.

