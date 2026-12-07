Rexy Backup & Restore – Build 2 (database version remains 7)

Install all files from the root of your existing Android Studio project.
Settings > Library & Data > Restore backup > Open. Select a Build 1 .rexybackup, review counts, confirm Merge & restore.

The importer accepts v1 JSON, checks structure, required field types, record counts, song keys, playlist relationships, lyrics payloads and limits (16 MiB, 100,000 records total). Build 1's SHA-256 checks writing/readback, not authentication; v1 does not contain a stored checksum.
Existing records win; missing songs remain referenced. Recent shortcuts remain bounded to 20, with local entries first; listening events retain the full imported history. Event deduplication uses exact content and multiplicity because v1 lacks stable event IDs. Settings fill only unset values; search history merges up to eight.
A verified pre-restore backup is stored in the app-private files/restore-safety directory, most recent after successful restore. No user-facing export of that safety file yet. Preferences are separate from Room and applied after the atomic DB merge; failures are reported.
No audio, playback queue or artwork restoration. No schema change. No destructive replace mode.
Test a repeat import first, then create a test playlist/favorite, export, remove that test item, and restore. Never clear your main app data solely for testing.
