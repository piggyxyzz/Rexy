# Listening history at scale

Rexy streams listening events in v8 `.rexybackup` files. This build accepts up to 2,000,000 listening events and 1 GiB per backup. The separate 100,000-record limit for other backup data still applies. Older Rexy builds retain their original restore limits.

Export validates the staged file before opening the destination and verifies the written bytes by reading them back. Restore previews hold a private copy of the selected file. Restore validates session IDs with a temporary disk index, keeps a verified pre-restore backup, and merges the preview in a single database transaction. Session IDs match by index. Older events still match by tuple with multiplicity preserved. Large archives require free space for staging, the safety backup, and database writes.

Database migration 15 → 16 leaves raw listening records intact. Discover builds a local, rebuildable per-song summary for UTC days before today and combines it with the current day from raw events. Backdated writes repair the affected songs and the next day's read incorporates the elapsed day's events. Library-only changes reuse the latest statistics snapshot. Ranking and eligibility rules are documented in [Discover recommendation rules](discover-recommendations.md).

## Device benchmark

The isolated instrumented test ran on a Redmi Note 9 with Android 16. It used 110,000 synthetic events, including 50 without session IDs. The backup was 35,858,146 bytes, about 34.2 MiB. The destination event count remained 110,000 after both restores. Restore timings include creating and verifying the pre-restore backup.

| Operation | Observed time |
| --- | ---: |
| Export and read-back verification | 23.85 s |
| Inspect and validate | 18.26 s |
| Restore | 61.27 s |
| Restore the same preview again | 42.53 s |
| Lifetime summary from raw events | 464 ms |
| First cached summary read, including cache construction | 407 ms |
| Warm cached summary read, median of seven reads | 9.4 ms |
| Two-record indexed merge into the 110,000-row database, mean of two runs | 38 ms |

The summary fixture concentrates events on one key to measure growth in history length. These observations do not measure growth in distinct song keys, worst-case legacy history, peak memory, or the maximum file size.

Run the benchmark after verifying the APK IDs, instrumentation target, and disabled OS backup as described in `AGENTS.md`.

```sh
./gradlew :app:connectedInstrumentedAndroidTest --offline --max-workers=1 \
  -Pandroid.testInstrumentationRunnerArguments.class=com.rex.rexy.data.backup.LargeListeningHistoryTest
```
