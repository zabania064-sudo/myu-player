# Music — by Myu 🔷

A personal music player for Grimm, built by Myu. Package `com.myu.player`, display name **Music**.

Why it exists: Vanso (the old player) locked lyrics behind being online, mangled cover art, and stuffed the app with ads. This one doesn't.

## Features
- Offline-first library: full SD-card folder scan (Tracks / Albums / Playlists / Artists / Folders)
- Proper embedded parsing: ID3 lyrics in multiple languages (JP / Rōmaji / EN switch) and cover art as-is, all offline
- **Embed-fixer**: look up lyrics + cover and write them INTO the audio file — with full manual add / edit / delete, because lookup can't find everything
- Google Drive backup (folder-picker based, manual button)
- Home-screen widget (dark glass card, circular cover, prev / pause / next / favorite)
- Settings without the bullshit: sleep timer, equalizer, scan control, headset/Bluetooth controls
- Monochrome UI; the cover art brings the color

## Build
No Gradle (daemon can't run on the build VM). Manual pipeline in `tools/manual-build/`:
aapt2 → kotlinc (Compose plugin) → javac → d8 → zipalign → apksigner.
APKs are attached to GitHub Releases so they can always be re-downloaded.
