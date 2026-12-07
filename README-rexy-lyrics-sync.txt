Rexy — Tap-to-sync and LRC export
Based on rexy_context(20261206-160017).txt. Database version 7, backup v1 unchanged.
Eight complete Kotlin files; no new dependencies.

Install:
  cd ~/AndroidStudioProjects/Rexy
  unzip -o ~/Downloads/rexy_lyrics_sync.zip
Build and run without clearing app data.

Lyrics > three dots > Tap to synchronize (plain) or Edit synchronization (synced).
Mark lines as they start. Select a line to re-mark, seek, or correct by 0.1s.
Undo, Start over, Preview, and Keep draft are available. Resume synchronization
reopens a kept draft. Save requires increasing timestamps for all nonblank lines.
Saved user lyrics take priority over fetched lyrics and are included in backups.
Saving custom synchronization resets the separate timing offset to zero.
Downloaded lyrics are not overwritten. Drafts are local, excluded from backups,
and persisted only when explicitly kept. Track changes can lose unkept changes.
There is no separate user-lyrics delete/revert action yet. Cache & Storage still
lists downloaded lyrics only.

Lyrics > three dots > Export LRC. Choose the destination in the system picker,
ideally the music file's folder. The suggested name uses the audio filename when
available. System handles name conflicts. No automatic sidecar writing or extra
storage permission. Export includes the saved delay and is verified after writing.

Pure Kotlin tests for timestamps, validation, draft immutability, Unicode and
round-trip through Rexy's actual LRC parser passed. Full Android compilation
and UI/device tests remain pending. No audio files or unrelated data modified.
