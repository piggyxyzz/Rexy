# Phase 7.5 full-library queue startup

Phase 7.4 measured 2.94 seconds from Play to the Media3 session reporting playback and a 1,149 ms main-thread dispatch delay at 10,000 tracks. Phase 7.5 repeats the same Play path with added stage probes on the Redmi Note 9. The app uses the isolated, non-debuggable benchmark build with R8 off, ART `speed` compilation, Dark appearance, and 1× animation scales. [Phase 7.4 integrated baseline](phase-7.4-whole-app-performance.md)

## Investigation

The diagnostic baseline used production code from `d35ee14` with measurement added. The table shows wall milliseconds for the first full-library Play at each size. The UI-snapshot column includes only snapshots recorded before the observer reported playback.

| Tracks | MediaItem creation on main | Controller setter on main | UI snapshots on main, total | Service applies timeline on main | Service captures queue on main | First Room transaction on worker |
| ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 1,000 | 21.4 | 16.6 | 34.7 | 104.5 | 4.7 | 30.6 |
| 5,000 | 37.8 | 55.3 | 82.9 | 519.9 | 27.2 | 197.6 |
| 10,000 | 55.3 | 91.9 | 136.9 | 852.2 | 30.4 | 409.7 |

- With Media3 1.11.1, `MediaControllerImplBase.setMediaItems` marshals the list into Bundles and constructs a masking timeline for the controller. The receiving session later unwraps the items and forwards them to ExoPlayer. The controller setter timing covers its local work and the command submission. The gap from the controller setter returning to the service apply starting was 93, 160, and 196 ms. It includes command dispatch, session decoding and scheduling alongside other main-thread work, so exclusive Binder time needs a separate method trace.
- ExoPlayer's `setMediaItems` builds a source per item and applies the playlist through `setMediaSources`. At 10,000 tracks the original service block took 852 ms wall and 567 ms of main-thread CPU. The service probe encloses source construction, timeline application and synchronous callbacks. The candidate probes source construction and application independently.
- Rexy projected the queue on the optimistic timeline, on its explicit refresh call, and again on session timeline updates. Service persistence separately built Room rows and copied the list before posting the write. The 410 ms transaction already ran off main. The first write scales with row count, while subsequent position-only transactions in this run took roughly 1–3 ms.
- Startup ART counters are process-wide deltas from just before input to the first observed playing state. At 10,000 tracks the diagnostic baseline allocated about 103 MiB and recorded two GC events totaling 734 ms of ART GC time. Total ART GC time includes concurrent work. The heartbeat measures main-thread dispatch lateness and does not add together individual blocks.

## Implementation

For 1,000 or more entries, the controller builds MediaItems and any shuffled order on a cancellable worker. The in-process service path also builds MediaSources on that worker using the same default Media3 source factory. The live ExoPlayer still applies the full timeline, prepares, and plays on its application looper. Controllers targeting other sessions keep the MediaController path. [RexyPlaybackController](../app/src/main/java/com/rex/rexy/playback/RexyPlaybackController.kt), [RexyPlaybackService](../app/src/main/java/com/rex/rexy/playback/RexyPlaybackService.kt)

The UI projects a large immutable timeline on a worker and publishes its queue and selected index together. A newer snapshot cancels the previous projection. The service captures an immutable timeline and its matching position on the application thread. The existing serial persistence worker materializes the queue rows once per captured playlist and applies the normal transaction. A later position update reuses the same rows. The direct service path retains the existing MediaSession for observers and external controllers. It retains the same source order, indexed start, MediaItem listening tags, and restoration records. [PlaybackPersistence](../app/src/main/java/com/rex/rexy/playback/PlaybackPersistence.kt)

## Reproduction

Build and verify the APKs as in [Phase 7.4](phase-7.4-whole-app-performance.md#baseline-and-reproduction). For the before build, copy the benchmark harness and performance scripts to a clean `d35ee14` checkout and apply the linked diagnostic patch. [Baseline-only probes](performance/phase-7.5-baseline-probes.patch) Use the same separate Android user, benchmark runner, and options for both builds.

```sh
python3 tools/performance/integrated_baseline.py --sdk "$ANDROID_HOME" \
  --serial DEVICE_SERIAL --user BENCHMARK_USER_ID \
  --counts 10000 1000 5000 --queue-only --queue-profile --output /tmp/rexy75-run
```

`--queue-only` preserves the Phase 7.4 journey through its first Play, then runs the original cold and warm Songs swipes and checks session progress after another 15 seconds. `--queue-profile` records elapsed and thread CPU time for app-side stages. The benchmark retains the second Media3 controller used by Phase 7.4 to observe playback and the full queue. The results describe one measured repetition per size and build, with the Phase 7.4 run as an independent reference.

## Matched device results

The Redmi ran Android 16 at 1080 × 2340 and 60 Hz. Battery temperature was 21.3–22.3 °C across the runs. Startup ends when the observing Media3 controller reports `isPlaying`. Dispatch delay is the maximum heartbeat lateness during the Play stage. [Raw before-and-after device samples](performance/phase-7.5-device-samples.txt.gz)

| Tracks | Phase 7.4 Play (ms) | Matched Play (ms) | Phase 7.4 dispatch delay (ms) | Matched dispatch delay (ms) | Matched ART allocations (MiB) |
| ---: | ---: | ---: | ---: | ---: | ---: |
| 1,000 | 717 | 703.2 → 612.4 | 115 | 123.0 → 95.0 | 13.8 → 12.1 |
| 5,000 | 1,373 | 1,756.8 → 1,326.5 | 581 | 707.0 → 347.0 | 55.2 → 47.7 |
| 10,000 | 2,941 | 2,566.0 → 2,027.0 | 1,149 | 965.0 → 699.0 | 103.4 → 85.3 |

| Tracks | GC events | ART GC time (ms) | Blocking GC events | Blocking GC time (ms) |
| ---: | ---: | ---: | ---: | ---: |
| 1,000 | 0.0 → 0.0 | 0.0 → 0.0 | 0.0 → 0.0 | 0.0 → 0.0 |
| 5,000 | 2.0 → 2.0 | 451.0 → 521.0 | 0.0 → 0.0 | 0.0 → 0.0 |
| 10,000 | 2.0 → 2.0 | 734.0 → 837.0 | 0.0 → 1.0 | 0.0 → 447.0 |

| Tracks | MediaItems on worker (ms) | MediaSources on worker (ms) | Service timeline apply on main (ms) | First Room transaction (ms) |
| ---: | ---: | ---: | ---: | ---: |
| 1,000 | 35.2 | 69.2 | 51.5 | 27.3 |
| 5,000 | 54.3 | 220.0 | 187.4 | 241.5 |
| 10,000 | 83.0 | 422.1 | 395.4 | 395.4 |

At 10,000 tracks, the matched run was 539 ms faster to session playback, with 266 ms less maximum main-thread dispatch delay and 18.1 MiB fewer managed allocations. The main-thread CPU inside service application fell from 567 to 201 ms, while media-source construction used 349 ms of CPU on a worker. The local path bypasses the initial MediaController item transfer and its optimistic timeline. Media3 still builds and applies the authoritative timeline on main and publishes it to session observers. The 699 ms dispatch tail and the observed 447 ms blocking GC event remain material. Total GC time rose in the 5,000- and 10,000-track samples despite lower allocation totals.

The 1,000-track case adds a worker handoff and uses the prepared-source path. Smaller queues follow the regular MediaController command path. In both paths every track enters the same service timeline. The second test controller and instrumentation contribute work and allocated bytes. Reported durations describe this hardware and these runs.

The Media3 observer reported zero playback interruptions and zero queue-size changes during the roughly 24-second check at each size before and after the change. This check measures session state and progress during Songs swipes and the follow-on wait. Audio-device underrun telemetry is a separate measurement.

## Verification

All six matched startup runs completed on the Redmi. All 74 JVM tests and 22 isolated Android regression tests passed. The Android tests covered large-queue selection and order, persisted reorder and index, shuffle membership, superseded requests, queue restoration, listening sessions, fades, and player interactions. Each regression class started with fresh isolated app state. That isolates the restoration fixture from the previous class's running service.

A reorder regression caught one queue action being rejected while Media3 refreshed the source timeline. The controller now checks the visible source and destination tracks against the current timeline during a projection. The final regression run passed this case. The measured Play and Songs-scroll paths never call that queue-edit guard.

The Redmi returned to its original Android profile, and the temporary measurement user was removed.
