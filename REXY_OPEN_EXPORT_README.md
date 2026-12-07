# Rexy — Open-format export

Based on snapshot 20261206-155253. Two complete Kotlin source files, no patch application. Database version 7 and .rexybackup format v1 remain unchanged.

## Install
Extract into the Rexy project root and build. Settings > Backup & Restore > Export your data.

## M3U8
Choose Favorites or a saved playlist. The export contains an #EXTM3U header, #EXTINF metadata and absolute local audio paths in playlist order. UTF-8 encoding. Unavailable songs and paths Android cannot provide are skipped and reported, without deleting their Rexy records. Empty playlists produce a header-only file. On a different phone or computer, paths may need adjusting. Music is not copied. No import feature yet.

## History JSON
Contains all persisted play_events, oldest first: format rexy-listening-history, version 1, songKeyVersion 1, exportedAtMs, count, events. Each event holds songKey, title, artist, album, durationMs, startedAtMs (Unix epoch milliseconds), listenedMs, completed. No device-local database IDs. Active unfinished listening sessions are not included until recorded. This is documented JSON, not a Last.fm or ListenBrainz-specific format. History can contain sensitive personal information and is not encrypted.

## Verification
Both exports are written to temporary files, streamed to Android's chosen document, then read back and compared with SHA-256. A failed/cancelled save may leave an incomplete destination; do not rely on it. M3U8 core compiled and ran with simulated Android/Room APIs: ordering, Unicode, missing track handling, safe metadata, filename sanitization and read-back verification passed. Android UI, actual MediaStore path access and JSON serialization need device testing.
