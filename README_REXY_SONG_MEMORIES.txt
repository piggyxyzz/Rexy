Rexy — Song Memories
Based on rexy_context(20261206-161242).txt

Install: unzip -o ~/Downloads/rexy_song_memories.zip from project root.
Database migration 7 -> 8 adds song_memories only. Backup format 2 adds songMemories and counts; importer continues to accept v1 files. Old Rexy builds cannot restore v2 files.

Now Playing > three-dot button > Song memories. Add multiple dated notes, edit/delete, and see a dot when the song has notes. The dialog is pinned to the selected track; playback can continue. Saved notes are local, not encrypted. An unsaved draft is not persisted across activity/process recreation.
Settings > Backup & Restore > Export song memories exports standalone UTF-8 JSON (not a restore file). Complete backups include notes. Restoration merges by UUID, keeps existing conflicting notes, retains unmatched songs, and may restore notes deleted since the backup.

Test: add two notes; edit one; switch track and verify separation; reopen and restart; export notes; create v2 backup; delete a test note; restore it twice and confirm no duplicates. Verify a v1 backup still opens. Do not clear app data.

Validation: actual database, store and all three backup/export engine Kotlin files compiled against local Android/Room API stubs. SQLite migration and CRUD SQL exercised. Android/Compose build, Room annotation processing, device behavior and end-to-end document picker integration remain untested here.
