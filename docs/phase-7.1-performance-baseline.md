# Rexy Phase 7.1 performance baseline

## Reproduction

Run from the repository root with JDK 21, the project SDK, and one authorized Android device. The opt-in build property makes only the existing isolated app variant non-debuggable. It retains test signing, disables Android backup, and leaves R8 disabled. Set the MusicBrainz contact property to an empty value during measurement so no external lookups run.

```sh
./gradlew --offline --max-workers=1 -PrexyPerformanceBaseline -PrexyMusicBrainzContact= \
  :app:assembleInstrumented :app:assembleInstrumentedAndroidTest \
  -x :app:lintVitalInstrumented -x :app:lintVitalAnalyzeInstrumented -x :app:lintVitalReportInstrumented
python3 tools/performance/device_baseline.py --sdk "$ANDROID_HOME"
```

The lint exclusions let this benchmark build use the offline cache without the uncached lint dependency. With that dependency installed, omit the exclusions. The verifier checks the final app and test APK IDs, the target and runner in the merged manifest, and disabled Android backup. Use a fresh isolated install with music permission ungranted. The real-media test checks that permission remains ungranted and deletes only the exact fixture URIs it created.

For startup, supply the isolated device serial and an output path. The script installs only the verified app APK and requests ART `speed` compilation for that package. It records both Android’s launch classification and the process ID.

```sh
python3 tools/performance/device_baseline.py --sdk "$ANDROID_HOME" \
  --serial DEVICE_SERIAL --samples 7 --output /tmp/rexy-baseline-startup.csv
```

For the device suites, re-run manifest verification before invoking connected tests. Run the synthetic kernels in two batches so the 50,000-track sort and search fit comfortably within the runner session. Keep the owned-media case in a suite where music permission stays ungranted.

```sh
run_baseline() {
  python3 tools/performance/device_baseline.py --sdk "$ANDROID_HOME" || return
  ./gradlew --offline --max-workers=1 -PrexyPerformanceBaseline -PrexyMusicBrainzContact= \
    :app:connectedInstrumentedAndroidTest \
    -x :app:lintVitalInstrumented -x :app:lintVitalAnalyzeInstrumented -x :app:lintVitalReportInstrumented "$@" || return
  rg --no-filename ' I Rexy(Baseline|Phase5): ' \
    app/build/outputs/androidTest-results/connected/instrumented -g 'logcat-*.txt' \
    | sed -E 's/^.* I Rexy(Baseline|Phase5): //' >> /tmp/rexy-baseline-samples.txt
}

run_baseline '-Pandroid.testInstrumentationRunnerArguments.class=com.rex.rexy.benchmark.LibraryBaselineTest#syntheticLibraryWork' \
  -Pandroid.testInstrumentationRunnerArguments.baselineSizes=100,1000,5000,10000,25000
run_baseline '-Pandroid.testInstrumentationRunnerArguments.class=com.rex.rexy.benchmark.LibraryBaselineTest#syntheticLibraryWork' \
  -Pandroid.testInstrumentationRunnerArguments.baselineSizes=50000
run_baseline '-Pandroid.testInstrumentationRunnerArguments.class=com.rex.rexy.benchmark.SearchFrameBaselineTest,com.rex.rexy.benchmark.LibraryBaselineTest#ownedMediaStoreAndArtwork,com.rex.rexy.data.backup.LargeListeningHistoryTest#cachedLifetimeSummaryMatchesRawAcrossWritesRolloverAndClockRollback'
```

Use a new capture file for each full run. Optional runner filters `baselineMetrics` and `baselineUiQuerySizes` can resume a partial run. The connected test reports record raw samples in lines tagged `RexyBaseline` and `RexyPhase5` under `app/build/outputs/androidTest-results/connected/instrumented/`.

## Measurement scope

- The synthetic fixture uses deterministically shuffled titles, up to 500 artist labels, ten tracks per album, and unique URIs. The timed kernels call the production search, grouping, sorting, queue validation, media-item construction, and resolution code. The refactor exposes these kernels without changing their call sites or thread placement. Synthetic URIs do not point to audio files. Queue restoration accepts all simulated reads, so its timing excludes descriptor I/O and Room.
- The Search screen runs with Rexy’s normal Compose theme, row artwork component, gestures, and transitions. The query clock starts at the Compose state write and ends when the result session publishes. It includes test polling and scheduling and excludes physical keyboard input. Frame metrics use window total duration and sample three controlled swipes per size. Frame samples are correlated and one device run cannot establish a population tail.
- The real-media fixture copies one bundled MP3 with embedded cover art into 100 MediaStore rows owned by the isolated app. It measures the reader and a one-row removal. This tests the Android provider path, but uses one volume, one encoding, identical small artwork and an empty identity table. It does not establish MediaStore or artwork scaling at 50,000 real files.
- Java heap delta is sampled after requested GC and includes materialized stable identity strings. PSS is a single whole-process sample per size, includes instrumentation and warmed runtime state, and is not peak memory. Artwork bitmap-cache bytes count decoded pixel allocation independent of Java heap.
- Startup `am start -W` measures the initial activity draw with no music permission. Cold forces the isolated process to stop while preserving app data. Warm clears and recreates the task within the same process. Neither measures library readiness or playback readiness.
- The unchanged 110,000-event Room fixture concentrates events on a single song and exercises cache build, warm read, indexed merge, backdated repair and rollover. It does not establish distinct-key, mixed-day or concurrent invalidation performance. See [listening history at scale](listening-history-scale.md) for the broader backup experiment.

## Implementation audit

| Area | Current behavior and implications |
| --- | --- |
| MediaStore and incremental refresh | Rexy compares mounted-volume generations on ordinary lifecycle rechecks and can reuse the previous snapshot. Audio observer and identity changes force a full ordered query, cursor mapping and identity resolution. A one-song deletion still rebuilds the snapshot. Identity rows can require audio digests or embedded-tag reads, which the clean fixture excludes. See [RexyApp](../app/src/main/java/com/rex/rexy/ui/app/RexyApp.kt), [LocalSongReader](../app/src/main/java/com/rex/rexy/data/local/LocalSongReader.kt), and [SongFileIdentity](../app/src/main/java/com/rex/rexy/data/local/SongFileIdentity.kt). |
| Search and collection grouping | Search runs on the Default dispatcher. Each query scans track fields and separately scans artist matches. The broad-result comparator normalizes titles repeatedly during sort. Library groups build sorted album and artist lists off-main. Songs and detail pages currently sort within Compose `remember`, so a sort miss can run on the UI thread. See [SearchScreen](../app/src/main/java/com/rex/rexy/feature/search/SearchScreen.kt), [LibraryScreen](../app/src/main/java/com/rex/rexy/feature/library/LibraryScreen.kt), and [LocalMusicScreen](../app/src/main/java/com/rex/rexy/feature/library/LocalMusicScreen.kt). |
| Compose and state | Lazy lists use stable URI or collection keys. Search and Library retain session/scroll state, while positional player updates are separated from structural playback state. A new list can still trigger root and child derivations, including URI indexing, group/sort rebuilds and list equality checks. Window timings identify rendering risk. They do not attribute frames to recomposition, layout, image work or render-thread stalls. |
| Artwork | Requests are coalesced and size-tiered. Embedded reads/decodes use worker dispatch, with byte-limited bitmap and disk caches plus negative-result and revision caches. Source invalidation flushes revision knowledge, so broad invalidation on a one-file change deserves a trace with varied covers before changing cache policy. See [LocalArtworkReader](../app/src/main/java/com/rex/rexy/data/local/LocalArtworkReader.kt). |
| Queue | The timed media-item construction is called on the player thread. Applying it also replaces the Media3 timeline and rebuilds the controller’s queue snapshot. Restoration scans the library and resolves identities on a serial worker, checking each distinct candidate URI before posting the accepted queue back to the player. The measured construction and resolution kernels each exclude downstream player and database work. See [RexyPlaybackController](../app/src/main/java/com/rex/rexy/playback/RexyPlaybackController.kt) and [PlaybackPersistence](../app/src/main/java/com/rex/rexy/playback/PlaybackPersistence.kt). |
| Room statistics and invalidation | The listening event table indexes session identity, song identity and ordered time ranges. Cached lifetime summaries repair dirty songs and combine cached older days with raw current-day events. The one-key fixture measures history length. A separate many-key fixture is needed to test projection cost and bursts of invalidation from listening writes. See [RexyDatabase](../app/src/main/java/com/rex/rexy/data/local/RexyDatabase.kt) and [ListeningSummaryCache](../app/src/main/java/com/rex/rexy/data/local/ListeningSummaryCache.kt). |
| Startup and background work | MainActivity launches icon reconciliation on IO and starts appearance collection with the first composition. RexyApp connects its controller, starts permission-scoped library loading and metadata observation, and gates Home and Discover data work by destinations. The playback service recovers session state independently. A timestamp for usable library state and a startup trace are needed to separate time to first draw from background contention. See [MainActivity](../app/src/main/java/com/rex/rexy/MainActivity.kt) and [RexyApp](../app/src/main/java/com/rex/rexy/ui/app/RexyApp.kt). |

## Device and launch results

Measured on a Redmi Note 9, MediaTek platform `mt6768`, Android 16/API 36, 3,832,504 KiB of reported RAM, 1080 × 2340 at 60 Hz. The baseline is based on `1ae621a` with the benchmark-only workspace changes. Startup used the verified isolated non-debuggable APK, ART `speed` compilation, no music permission, and the normal launch activity. Kernel, Search UI and Room measurements ran under connected instrumentation with the same non-debuggable variant. ART/JIT state inside instrumentation, background device activity and thermal state were not held fixed.

| Activity launch | Samples | Median `TotalTime` | Range |
| --- | ---: | ---: | ---: |
| Cold process | 7 | 891 ms | 853–919 ms |
| Warm activity recreation | 7 | 112 ms | 85–151 ms |

Android classified every launch as requested, and each warm launch used its preceding cold launch’s process. The samples characterize initial draw with permission ungranted. They cannot show whether a populated-library startup competes for CPU or I/O with that first draw.

## Synthetic libraries

Timings are medians in milliseconds. Each kernel has seven measured samples and two warm-ups through 10,000 tracks, and three samples and one warm-up at 25,000 and 50,000.

| Tracks | Metadata creation | Narrow search | Broad search | Title sort | Collection grouping | Queue validation | Build MediaItems | In-memory restore |
| ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 100 | 0.96 | 5.67 | 18.31 | 12.51 | 5.70 | 0.41 | 1.29 | 0.52 |
| 1,000 | 2.79 | 50.33 | 239.92 | 181.32 | 51.97 | 0.78 | 3.22 | 3.61 |
| 5,000 | 10.28 | 244.30 | 1,505.99 | 1,209.21 | 257.46 | 4.55 | 13.17 | 10.56 |
| 10,000 | 19.88 | 480.11 | 3,304.74 | 2,664.63 | 520.90 | 9.44 | 26.87 | 36.77 |
| 25,000 | 64.77 | 1,177.33 | 8,912.02 | 7,360.03 | 1,287.02 | 34.35 | 78.96 | 105.13 |
| 50,000 | 91.90 | 2,332.34 | 18,430.20 | 15,226.27 | 3,315.95 | 154.73 | 192.41 | 242.56 |

| Tracks | Retained Java heap delta (MiB) | Process PSS (MiB) | Search publication (ms) | Scroll frames | Frame p50 (ms) | Frame p95 (ms) | Frames over 16.67 ms | Lost callbacks |
| ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 100 | 0.06 | 23.68 | 122.71 | 93 | 11.63 | 16.70 | 5.4% | 0 |
| 1,000 | 0.44 | 40.69 | 523.04 | 106 | 10.03 | 14.20 | 0.0% | 0 |
| 5,000 | 0.54 | 40.07 | 1,627.20 | 96 | 9.96 | 14.00 | 1.0% | 0 |
| 10,000 | 2.11 | 44.42 | 3,133.57 | 95 | 9.92 | 13.46 | 0.0% | 0 |
| 25,000 | 10.91 | 54.06 | 8,374.54 | 97 | 9.83 | 13.71 | 1.0% | 0 |
| 50,000 | 19.83 | 73.78 | 18,155.27 | 94 | 9.70 | 12.88 | 1.1% | 0 |

Search publication is the median of three query changes. The frame p95 uses the nearest-rank method. The 16.67 ms column counts frame durations above a 60 Hz interval, a rough budget measure with no presentation-time attribution.

## Real media, artwork and Room

| Workload | Samples | Observed time |
| --- | ---: | ---: |
| First MediaStore scan of 100 owned MP3 rows | 1 | 60.70 ms |
| Subsequent scans of the 100 rows | 7 | 15.24 ms median |
| Mounted-volume generation check | 7 | 2.22 ms median |
| Generation check and rescan after removing one row | 1 | 20.44 ms |
| Cold embedded artwork loads, 16 serial requests | 1 batch | 640.50 ms |
| Same 16 artwork requests from memory | 1 batch | 0.18 ms |
| Same 16 artwork requests after evicting bitmap memory | 1 batch | 64.47 ms |
| Room raw lifetime summary, 110,000 events | 1 | 402.09 ms |
| Room first cached summary including cache construction | 1 | 360.25 ms |
| Room warm cached summary | 7 | 2.65 ms median |
| Room indexed two-record merge | 2 | 13.26 ms mean |

The 16 decoded covers occupied 2,048 KiB in the bitmap cache and 8 KiB on disk for this repeated small-cover fixture. Disk timings include decoding the cached thumbnails. The one-row deletion still causes a new full scan, which is visible at 100 tracks. The 100-file fixture offers no evidence about the cost of incremental changes on a large real library. The Room run passed its backdated write, update, deletion and rollover assertions.

## Demonstrated bottlenecks

- Broad search took 18.43 s at 50,000 tracks, compared with 2.33 s for a query with one hit. Both queries scan all rows. The additional work in the broad query is principally match sorting and result allocation. The comparator calls display-title normalization inside the sort, and even the narrow query normalizes fields on every scan. The timing gap identifies broad matching and ordering for the first CPU profile.
- Title sort took 1.21 s at 5,000 tracks and 15.23 s at 50,000. The title sort runs in a Compose calculation on the Songs and collection detail paths. Those measured kernel times make this a main-thread responsiveness risk even before a navigation trace. Collection grouping also reached 3.32 s at 50,000, but its production call already runs off-main.
- Once Search results were present, scroll-frame p95 ranged from 12.88 to 16.70 ms across the six synthetic sizes with 93–106 frames per size. The sampled scroll frames show less evidence of a library-size bottleneck than query publication. Real artwork and recomposition attribution still require a separate trace.
- MediaItem construction was 192 ms at 50,000 tracks before applying the timeline or rebuilding its UI snapshot. The in-memory restore kernel took 243 ms with precomputed identities and simulated readable files. The production call sites warrant separate measurement of main-thread apply and real descriptor I/O.
- Cold artwork work took approximately 40 ms per cover in the single serial batch. The disk and memory tiers were substantially faster for the measured fixture. A mixed-cover scroll trace is needed before attributing frame costs to decoding or cache misses.

## Phase 7.2 and later

1. **Phase 7.2, Search and song ordering.** Profile the repeated field normalization and comparison work, then test precomputed sort and match keys and moving the existing Songs/detail sort out of composition. Preserve ranking ties, metadata refresh behavior, query cancellation and the existing stable list identities. Compare narrow queries, broad queries and a real tap to change sort at 5,000, 25,000 and 50,000 tracks.
2. **Phase 7.3, queue and list responsiveness.** Trace the time from tapping Play All to the first playable item, including media-item construction, timeline application and queue snapshot rebuild. Test preparing immutable items away from the player thread while preserving request cancellation, queue order and listening accounting. Capture Search scroll traces with real covers before changing artwork scheduling or Compose state propagation.
3. **Phase 7.4, real library I/O and startup.** On a disposable device or storage volume, measure time to the usable library at large real-file counts, alongside first draw, one-track changes, identity repair, volume return and mixed artwork. Evaluate incremental scanning only after the trace isolates the dominant costs.
4. **Phase 7.5, listening statistics.** Reuse the 110,000-event fixture with many unique song keys, current-day events and concurrent writes. Verify query plans, projection sizes and invalidation rates before considering further indexes or read coalescing. The one-key warm cache result places this behind Search and sort.

## Run provenance

[Raw device samples](performance/phase-7.1-device-samples.txt) and [startup samples](performance/phase-7.1-startup.csv) retain the measurements used here. The earlier instrumentation run ended partway through its 50,000-track case. The recorded operations through that point are reused. The MediaStore and artwork pilot recorded every timed operation before its teardown attempted a second deletion of the already removed fixture. That test cleanup was corrected and the 99 remaining synthetic MP3s from that run were verified and removed. Those timings are retained as pilot measurements. The earlier Search publication times through 25,000 tracks are reused. Frame samples from its virtual swipe pilot were excluded from the report.

The resumed 50,000-track kernel case and the resumed Search and scroll case both passed on the isolated device. The earlier JVM run passed all 73 tests.
