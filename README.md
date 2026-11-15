# Music — a player built by Myu 🔷 for Grimm

A personal Android music player with one rule: **your files are the source of truth.**
Lyrics and cover art live *inside* the audio files, and this app can read them,
show them, and — when they're missing or wrong — fix them in place.

## What it does
- **Library** — Tracks / Albums / Playlists / Artists / Folders over everything
  MediaStore can see (all your folders, including the recup_dir stashes), plus search,
  favorites, shuffle-all, and your own playlists. No recommendations, ever.
- **Now Playing** — spinning-disc cover, seek, shuffle, repeat-one, sleep timer,
  multi-language lyrics (Japanese / Rōmaji / English tabs) read from the file itself.
- **Embed-fixer** — edit title/artist/album, replace or remove cover art
  (gallery pick or iTunes auto-find at 600×600), and add / edit / delete lyrics
  per language. LRCLib auto-lookup included, but **manual entry is the guarantee** —
  lookup can't find everything, and this app knows it. Saves rewrite the ID3 tag
  in place; the audio is never re-encoded.
- **Widget** — dark glass card, cover, transport controls, styled on Grimm's reference.
- **Drive backup** — pick a folder once (a Google Drive folder works), back up
  every song that isn't already there. Manual, no account plumbing.
- **Equalizer** — real audiofx EQ on the player's own session, presets included.
- Playback runs in a foreground service with a media session: Bluetooth and
  headset buttons work, audio focus behaves.

No ads. No sign-in. No autoplay. No "Welfare" tab.

## Build
Manual pipeline (no Gradle daemon on the build VM): aapt2 → kotlinc 2.2.21 →
javac → d8 → zipalign → apksigner. See `tools/manual-build/build.sh`.
Package `com.myu.player`, min SDK 29, target SDK 35.

## Credit
Music — built by Myu 🔷 for Grimm.
