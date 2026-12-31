# Rexy Phase 7.4 whole-app performance

## Baseline and reproduction

The baseline uses production source at `a4ba4ce`. The instrumentation launches Rexy's real MainActivity and plays through its production Media3 controller and service. It uses a verified isolated application and runner, with backup disabled, test signing, no debugger, R8 disabled, and ART `speed` compilation. Animation settings stay at 1×. Automatic lyrics fetching and external metadata lookup are disabled. This keeps the run comparable to the earlier phases while making data, rendering, navigation, and playback active together. [Phase 7.1 baseline](phase-7.1-performance-baseline.md), [Phase 7.2 search and sorting](phase-7.2-search-and-sorting.md), [Phase 7.3 rendering and artwork](phase-7.3-rendering-artwork-memory.md).

Build as in [Phase 7.1](phase-7.1-performance-baseline.md#reproduction). Use an authorized disposable secondary Android user named `RexyPhase74` with an empty MediaStore library. Switch to that user and unlock it before running. Allow the screen to stay on during setup. The runner verifies both APKs and the merged runner target, checks the foreground user's ID and name, and clears only the isolated benchmark package for that user between tiers. The test refuses to seed the primary user or a user with existing music. Restore the original user and remove the disposable user after testing.

```sh
python3 tools/performance/integrated_baseline.py --sdk "$ANDROID_HOME" \
  --serial DEVICE_SERIAL --user BENCHMARK_USER_ID --counts 1000 5000 10000 \
  --output /tmp/rexy74-baseline
python3 tools/performance/summarize_integrated.py /tmp/rexy74-baseline/*.samples.txt
```

Run the same command against any later candidate build, keeping device, appearance, counts, animation scales, and soak duration fixed. Save each iteration to its own output directory. For a separate profiling pass, add `--stacks`. That samples non-idle main-thread stacks every 13 ms during each stage and adds overhead. For compositor presentation, scheduling, and GPU memory, start Perfetto just before the activity launches. The streaming log marks completion of fixture setup with `integrated_run`. Keep traced runs separate from the headline timings.

```sh
adb -s DEVICE_SERIAL shell perfetto --txt -c - \
  -o /data/misc/perfetto-traces/rexy-phase74.perfetto-trace \
  < tools/performance/integrated_trace.pbtxt
adb -s DEVICE_SERIAL pull /data/misc/perfetto-traces/rexy-phase74.perfetto-trace /tmp/
```

## What the workload represents

- The fixture creates one playable MP3 and MediaStore row per track, with ten tracks per album and two albums per artist. Real embedded ID3 picture frames contain generated covers with JPEG and PNG encodings, square and rectangular crops, and long edges of 320, 768, or 1,600 pixels. A quarter of the albums have no cover. Covers repeat by album and across the corpus. Audio comes from the bundled short MP3 and is looped to construct the fixture, with long tracks at the start of the queue.
- Room contains four listening events per track spanning the past 151 days and twelve overlapping playlists. The first track has imported, time-synced lyrics. Test setup and deletion time are outside the journey measurements. Fixture preparation warms the platform filesystem and MediaStore caches before launch.
- Real-time touch, hardware Back, and IME input drive Library Songs and playlists, Home carousel and scrolling, Discover, broad Search, player expansion and collapse, synchronized lyrics, the Up Next queue, and the sleep timer. Queue playback starts from the Library's normal Play control. The soak alternates Home and Discover with playback active.
- Window FrameMetrics record total frame duration, the platform deadline, GPU, layout, draw, sync, and command-issue durations. The summary counts a missed app deadline when total duration meets or exceeds the reported deadline. SurfaceFlinger presentation jank requires separate FrameTimeline attribution. Stage boundaries include a 500 ms settling window on successful actions. Percentiles use nearest rank within a stage and run.
- Interaction latencies end at the first observed accessibility landmark or playback state. They include accessibility polling and, for Search, shell input delivery. The main-thread heartbeat measures dispatch lateness from a 32 ms recurring probe. Recomposer changes count change-applying passes across active roots.
- Memory readings include test harness overhead. They record process PSS, managed heap, native allocator bytes, decoded bitmap-cache bytes, and ART allocation and GC counters. Requested GC samples estimate remaining occupancy, and object-level retention requires a heap analysis. Playback checks compare session position with elapsed time and record reported interruptions, queue changes, and current index. These checks can detect session stalls and state transitions. Output-side audio underrun attribution needs an audio trace.

## Relevant production paths

| Journey | Work triggered |
| --- | --- |
| App launch and Library | MainActivity starts appearance and launcher reconciliation. RexyApp reads the permission-scoped MediaStore snapshot on IO, publishes it to Compose, and resolves local metadata. Library grouping and Songs ordering use worker dispatchers. The launch landmark measures the Home heading after fixture setup in an instrumentation process. Songs readiness is measured separately. [MainActivity](../app/src/main/java/com/rex/rexy/MainActivity.kt), [RexyApp](../app/src/main/java/com/rex/rexy/ui/app/RexyApp.kt), [LibraryScreen](../app/src/main/java/com/rex/rexy/feature/library/LibraryScreen.kt) |
| Full-library Play | The playback controller builds MediaItems, applies the Media3 timeline, rebuilds its UI queue snapshot, and prepares playback. The service manages playback and persistence. The test's additional controller observes the session and receives the large timeline too. [RexyPlaybackController](../app/src/main/java/com/rex/rexy/playback/RexyPlaybackController.kt), [RexyPlaybackService](../app/src/main/java/com/rex/rexy/playback/RexyPlaybackService.kt) |
| Player and Up Next | The player expands one surface between mini and full states, with artwork and glass treatment. When Up Next composes, the host resolves display metadata against the library and the sheet builds a key map for queue rows. The list itself is lazy. [RexyPlayerHost](../app/src/main/java/com/rex/rexy/ui/player/RexyPlayerHost.kt), [RexyQueueSheet](../app/src/main/java/com/rex/rexy/ui/player/RexyQueueSheet.kt) |
| Home, Discover and Search | Home and Discover react to library and listening changes and rank on workers. Search builds and reuses its Phase 7.2 index for the library snapshot. All three use the existing transitions and artwork pipeline in the measured app. [HomeMixRanking](../app/src/main/java/com/rex/rexy/feature/home/HomeMixRanking.kt), [DiscoverRankings](../app/src/main/java/com/rex/rexy/feature/discover/DiscoverRankings.kt), [SearchScreen](../app/src/main/java/com/rex/rexy/feature/search/SearchScreen.kt) |

## Integrated Redmi Note 9 results

The Redmi Note 9 ran Android 16 at 1080 × 2340 and 60 Hz. Battery temperature was 22.0–22.6 °C around the three runs. The tables show one completed Dark run per tier with the same APKs and a 60-second Home and Discover soak after the interactive journey. For the tabs, the timing table shows the first visit during the individual journey. The playback check spans the whole sequence after the session begins. Phase 7.2 synthetic kernel and Phase 7.3 component harness measurements remain separate references. [Raw Dark device samples](performance/phase-7.4-device-samples.txt.gz)

| Interaction (ms) | 1,000 | 5,000 | 10,000 |
| --- | ---: | ---: | ---: |
| Activity launch → Home heading | 1,944 | 1,513 | 1,915 |
| Library tab → overview | 404 | 520 | 478 |
| Songs entry → count visible | 515 | 402 | 396 |
| Play → session playing | 717 | 1,373 | 2,941 |
| First Home return | 292 | 677 | 715 |
| First Discover → Rediscover | 654 | 1,384 | 2,700 |
| Search entry → search field | 336 | 228 | 234 |
| Search input → broad result count | 1,014 | 846 | 1,009 |
| Expansion swipe → player controls | 1,676 | 1,467 | 1,353 |
| Open lyrics → visible synced line | 401 | 404 | 496 |
| Open Up Next → queue heading | 405 | 410 | 714 |
| Open sleep timer → sheet heading | 312 | 312 | 313 |
| Full-library Play maximum main-thread delay | 115 | 581 | 1,149 |
| Up Next maximum main-thread delay | 138 | 126 | 113 |

| Frame duration p50 / p95 / p99 (ms) | 1,000 | 5,000 | 10,000 |
| --- | ---: | ---: | ---: |
| Library → Songs | 34.7 / 170.6 / 172.9 | 33.5 / 111.2 / 166.2 | 27.4 / 188.0 / 196.8 |
| Full-library Play | 18.0 / 33.0 / 170.1 | 33.9 / 54.0 / 578.3 | 14.8 / 21.3 / 57.3 |
| Songs cold scroll | 14.0 / 19.7 / 60.5 | 14.2 / 34.5 / 64.3 | 14.6 / 32.6 / 62.3 |
| Songs warm scroll | 14.4 / 20.4 / 23.2 | 12.9 / 17.8 / 21.5 | 13.1 / 20.7 / 22.6 |
| Playlist navigation | 15.0 / 55.6 / 88.6 | 14.4 / 51.0 / 98.7 | 16.0 / 51.5 / 107.7 |
| Home | 16.0 / 20.5 / 39.5 | 16.0 / 31.7 / 58.3 | 14.6 / 27.7 / 56.7 |
| Discover | 12.5 / 20.6 / 39.7 | 12.1 / 20.9 / 30.3 | 12.7 / 20.8 / 33.6 |
| Search | 12.4 / 46.1 / 90.9 | 13.3 / 47.7 / 102.9 | 13.7 / 41.8 / 94.5 |
| Player expansion swipe | 22.6 / 86.1 / 131.6 | 30.0 / 87.4 / 139.0 | 35.6 / 87.7 / 143.2 |
| Lyrics | 18.2 / 29.5 / 91.7 | 20.1 / 36.9 / 96.4 | 19.5 / 28.2 / 93.6 |
| Up Next queue | 21.3 / 56.6 / 160.1 | 21.2 / 63.4 / 160.7 | 21.3 / 59.3 / 153.7 |
| Sleep timer sheet | 19.6 / 40.8 / 50.4 | 19.3 / 51.7 / 53.7 | 19.4 / 40.2 / 46.1 |
| Player collapse | 16.2 / 32.4 / 48.4 | 13.4 / 29.6 / 32.4 | 13.9 / 28.6 / 30.5 |
| Playback soak | 13.0 / 32.8 / 51.8 | 13.1 / 34.2 / 55.9 | 12.9 / 33.3 / 57.3 |

| Missed app deadlines / frames with deadline | 1,000 | 5,000 | 10,000 |
| --- | ---: | ---: | ---: |
| Library → Songs | 3/29 | 11/48 | 10/38 |
| Full-library Play | 2/60 | 4/92 | 6/180 |
| Songs cold scroll | 14/171 | 13/166 | 16/172 |
| Songs warm scroll | 11/180 | 6/170 | 5/173 |
| Playlist navigation | 30/213 | 32/245 | 42/258 |
| Home | 8/273 | 9/297 | 10/307 |
| Discover | 5/298 | 5/322 | 5/428 |
| Search | 13/255 | 16/233 | 15/246 |
| Player expansion swipe | 6/110 | 7/98 | 8/92 |
| Lyrics | 7/162 | 3/157 | 4/165 |
| Up Next queue | 8/228 | 14/241 | 14/254 |
| Sleep timer sheet | 2/84 | 5/83 | 3/86 |
| Player collapse | 1/41 | 0/43 | 1/40 |
| Playback soak | 59/2656 | 60/2444 | 72/2779 |

| Memory and soak | 1,000 | 5,000 | 10,000 |
| --- | ---: | ---: | ---: |
| Post-GC PSS at Songs readiness (MiB) | 89.7 | 92.3 | 113.1 |
| Post-GC PSS before soak (MiB) | 147.9 | 165.8 | 189.5 |
| PSS after soak before requested GC (MiB) | 177.2 | 195.0 | 214.4 |
| Post-GC PSS after soak (MiB) | 151.6 | 177.0 | 193.8 |
| Post-GC Java heap before → after soak (MiB) | 15.5 → 16.0 | 33.4 → 35.2 | 55.4 → 59.1 |
| Post-GC native allocated before → after soak (MiB) | 68.1 → 71.0 | 75.0 → 72.0 | 69.6 → 65.1 |
| Decoded bitmap cache after soak (MiB) | 16.0 | 15.9 | 15.3 |
| ART allocations during soak (MiB) | 178.6 | 526.3 | 954.9 |
| ART GC count and total time during soak (ms) | 5.0 / 577.0 | 11.0 / 2422.0 | 22.0 / 5501.0 |
| Blocking GC count and total time during soak (ms) | 0.0 / 0.0 | 1.0 / 187.0 | 1.0 / 401.0 |
| Soak recomposer change-applying passes | 1487 | 1476 | 1567 |
| Playback wall time / position progress (s) | 104.73 / 104.66 | 107.24 / 107.20 | 109.42 / 109.61 |

The session reported zero playback interruptions and zero queue-size changes at all three tiers. The 10,000-track Play stage recorded a 1,149 ms dispatch delay even though the delivered-frame p99 was 57 ms. A blocked main thread can go without submitting a frame, so the dispatch and interaction measurements matter for this stage. The soak showed growing ART allocation and GC time alongside a much smaller increase in post-GC heap within each run. Object-level retention and audio output gaps below session-observation granularity need separate measurements.

## Light-mode profiling pass

A separate 1,000-track Light run completed the same journeys with a 15-second soak, stack sampling, artwork diagnostics, and Perfetto enabled. The full-library Play stage sampled `BinderProxy.transactNative` six times and also sampled Media3 controller command handling. Those samples point to controller and timeline work for the first attribution pass. The Light profile uses extra observation, so its timings are excluded from the Dark baseline tables. [Raw Light profile samples](performance/phase-7.4-light-profile.txt.gz)

The cold Songs scroll extracted and decoded 11 covers. The warm scroll recorded 32 memory hits and zero extractions. Playlist navigation recorded 37 extractions and 28 decodes. Queue browsing recorded 32 memory hits and zero decodes, while the queue's GPU duration p95 was 33.8 ms and player expansion's was 31.7 ms. These stage samples support profiling artwork-heavy playlist entry and the player or queue transitions separately. The GPU duration measurement covers frame completion and needs render-pass attribution to identify a particular effect.

The trace captured 2,876 MainActivity surface records. FrameTimeline marked 98 with an app deadline miss, 1,179 with SurfaceFlinger scheduling, 976 with buffer stuffing, and 35 as dropped frames. Labels can overlap. These are compositor records from the instrumented Light run. Window deadline counts are reported per stage above. Scheduler samples attributed 9.82 seconds of CPU to Rexy's main thread and 8.88 seconds to RenderThread over the recorded interval. The trace contained zero app stage markers, so compositor counts and scheduler totals are reported for the whole capture. GPU duration comes from FrameMetrics. A supported GPU memory counter or allocation profiler is required for GPU memory attribution.

## Bottlenecks in priority order

1. **Starting playback for the full library.** Play took 0.72, 1.37, and 2.94 seconds as the library grew. The maximum main-thread dispatch delay grew from 115 to 581 to 1,149 ms. Time MediaItem creation, timeline transfer and application, and queue snapshot construction separately before changing the controller. The extra observer controller can add timeline work, so confirm the split with the app's controller alone.
2. **Discover readiness and allocations during tab reuse.** The first Rediscover landmark rose from 0.65 to 2.70 seconds while Discover frame p95 held near 21 ms. The soak allocated 179, 526, and 955 MiB as the library grew, while the number of recomposer change-applying passes remained in the same range. Profile the listening-history query and ranked projections separately from transition work, then attribute allocations to their call sites. The measurements establish churn and GC cost at the process level.
3. **Library and player transition tails.** The 10,000-track Library → Songs stage missed 10 of 38 app deadlines, and Playlist navigation missed 42 of 258. Player expansion p95 was 86–88 ms across all tiers. Up Next's first heading took 405–714 ms and the queue stage p95 was 57–63 ms. The 10,000-track warm Songs scroll p95 was 21 ms. Trace transition CPU and GPU overlap, initial queue metadata mapping, and change-applying roots before tuning any individual surface.

The three baseline sizes use deterministic tagged media and seeded listening history. The 25,000- and 50,000-track fixture sizes are supported by the runner and are outside the measured results. At 10,000 tracks the file and Room setup already took several minutes on the phone, before the timed journey and exact-URI cleanup. Repeat matched runs before claiming an improvement. Keep the existing visual design and animation settings in both rounds.

## Verification

All three isolated Dark runs and the 1,000-track Light profiling run passed on the Redmi. All 74 existing JVM tests passed. The device returned to its original Android user and the temporary benchmark user was removed. Production sources and the personal Rexy package were untouched.
