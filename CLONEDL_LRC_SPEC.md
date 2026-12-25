# CloneDL × Music — Synced Lyrics (LRC) Handoff Spec (2026-12-25)

Grimm's idea: CloneDL holds the LRC fetch, not Music. At download time
CloneDL fetches synced lyrics from LRCLIB and saves them with the track;
Music just reads them.

Status (honest): Music v0.5.0 implements the READING side plus its own
LRCLIB fetch/cache as the interim path, because CloneDL is a separate
repo/build and was out of scope for the v0.5.0 Music build. The CloneDL
side below is spec only until its own build picks it up. When CloneDL
ships this, Music needs no change — sidecar already wins priority.

## Contract

For every downloaded audio file `…/<name>.<ext>` CloneDL should, after a
successful download + tagging:

1. Query LRCLIB for synced lyrics:
   - `GET https://lrclib.net/api/get?artist_name=<artist>&track_name=<title>&duration=<seconds>`
   - Fallback: `GET https://lrclib.net/api/search?track_name=<title>&artist_name=<artist>`,
     pick the candidate with `syncedLyrics` whose `duration` is closest
     to the track's (wrong-duration LRC drifts).
   - Send a real `User-Agent` (e.g. `CloneDL/<version>`).
2. If `syncedLyrics` is present and parses as LRC (at least one
   `[mm:ss.xx]` line), save it verbatim as the sidecar:
   `…/<name>.lrc` — same folder, same basename as the audio file,
   UTF-8, no BOM.
3. Optionally also embed: Music's ID3 writer stores plain USLT variants
   (JP/Romaji/EN); embedding the LRC text as a USLT frame is acceptable
   too (Music detects timestamps in embedded lyrics), but the sidecar
   is the primary contract — it survives re-tagging and is inspectable.
4. No synced lyrics found = write nothing. Never write a plain-lyrics
   `.lrc` (untimed text in an .lrc file would shadow a later good
   fetch, because Music reads the sidecar first).
5. Failure (network, 404, parse) must never fail the download. Log and
   move on; Music's own fetch/cache covers the gap.
6. Re-download / overwrite of a track should refresh the sidecar the
   same way; deleting a track in CloneDL should offer to delete its
   `.lrc` with it.

## Music side (shipped v0.5.0, `core/LyricsSync.kt`)

Resolution order in the lyrics panel:
1. Sidecar `<name>.lrc` beside the audio file (read-only; Music never
   writes next to user files).
2. Embedded lyrics text carrying LRC timestamps.
3. App-private cache of a previous LRCLIB fetch (backed up).
4. LRCLIB fetch (exact, then search/closest-duration), cached;
   misses remembered 7 days.

Display: current line highlighted + auto-scroll, tap line to seek,
per-track offset ±0.1/±0.5 s (saved), JP/Romaji/EN embedded variants
inherit timings when their non-blank line count matches the synced
lines exactly (no guessing otherwise; synced original gets its own tab).

## Why CloneDL-side is better (when it lands)

- Fetch happens once, at download, with the metadata CloneDL already
  knows (exact title/artist/duration from the source).
- The `.lrc` travels with the file (backup, other players, re-install)
  instead of living in one app's cache.
- Music stays offline for lyrics in the common case.
