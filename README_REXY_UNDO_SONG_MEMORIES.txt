Rexy — Undo Song Memories (UI rollback)

Extract into the project root. These three complete Kotlin files come from the last pre-Song-Memories snapshot (20261206-161242).

Remove the unused SongMemoryMenu.kt if present:
rm -f app/src/main/java/com/rex/rexy/ui/player/SongMemoryMenu.kt

Keep SongMemoryStore.kt, RexyDatabase.kt, RexyBackupExporter.kt and RexyBackupRestorer.kt from the Song Memories update. Database version 8 must remain if the application has already opened it. The dormant table and backup v2 compatibility preserve any existing notes. Do not clear app data or uninstall.

The UI and standalone export options revert to their pre-update state. The restore preview may still list song memories in v2 backups.
