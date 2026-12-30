# Pre-release measurements on Redmi Note 9

Measured on 2026-12-30 using the connected merlinx at 1080 × 2340, 60 Hz, USB power, and 1× for all three Android animation scales. The starting build included the local uncommitted changes. Both sides used non-debuggable instrumented builds, speed compilation and the disposable secondary Android profile. The initial and resumed passes were separated by a host restart. Battery readings at the start of the later Light and Dark controls were 28.4 and 28.6 °C. The final traced run was near 29 °C. Device temperature, system caches and tracing overhead varied. Read single-run frame tails as observations, not statistical estimates of a gain. The runner verified both APK IDs, target and disabled backup. Only the instrumented package was reset. The 16.67 ms display interval is a target. Android can assign a different deadline per frame. The missed count uses total duration at least that deadline, excluding missing deadlines.

## Integrated journeys

The strongest evidence is less work when opening and reordering a large queue, processing playback ticks and matching saved lyrics. The 60 Hz goal remains unmet. There was no consistent across-the-board reduction in slow frames.

Dark, 1,000 tracks, fresh fixture and app caches each time. Each cell shows **p95 / p99 ms · missed / known deadlines · frames over 50 ms**. The original column uses the first available complete stage from the starting attempts. The last column uses the same device with Perfetto during navigation. The middle column is a separate untraced control before the final sheen adjustment. The middle soak was 30 seconds, the last was 60 seconds. Raw totals depend on frame count and soak length.

| Stage | Before | After seek, untraced | Final, traced |
|---|---:|---:|---:|
| Library to Songs | 229.16 / 237.78 · 7/23 · 10 | 218.05 / 226.67 · 6/25 · 12 | 207.07 / 219.91 · 5/27 · 11 |
| Play library | 74.46 / 137.65 · 3/62 · 5 | 112.60 / 158.01 · 4/57 · 6 | 68.30 / 95.97 · 3/65 · 6 |
| Cold Songs scroll | 19.56 / 42.92 · 13/160 · 1 | 22.32 / 70.23 · 11/165 · 4 | 19.47 / 23.72 · 19/162 · 1 |
| Warm Songs scroll | 53.69 / 62.66 · 13/169 · 10 | 19.51 / 21.33 · 7/172 · 0 | 17.98 / 19.41 · 15/160 · 0 |
| Playlist navigation | 68.81 / 99.06 · 39/215 · 19 | 61.19 / 112.32 · 35/243 · 16 | 74.47 / 131.33 · 56/233 · 16 |
| Home | 23.84 / 74.98 · 24/258 · 8 | 34.23 / 66.05 · 21/256 · 5 | 43.25 / 80.72 · 47/273 · 11 |
| Discover | 32.03 / 58.12 · 27/220 · 7 | 34.94 / 51.97 · 32/236 · 3 | 29.62 / 54.54 · 41/221 · 4 |
| Search | 50.88 / 117.37 · 39/230 · 13 | 49.49 / 104.05 · 27/258 · 12 | 53.65 / 94.04 · 35/252 · 16 |
| Player expansion | 82.49 / 134.17 · 13/67 · 13 | 66.52 / 149.58 · 5/102 · 11 | 89.13 / 146.79 · 9/99 · 13 |
| Lyrics | — | 27.69 / 117.53 · 4/180 · 4 | 31.00 / 98.97 · 5/193 · 4 |
| Queue | — | 62.97 / 178.29 · 10/221 · 18 | 54.79 / 175.90 · 9/234 · 13 |
| Sleep timer | — | 44.10 / 53.90 · 2/76 · 2 | 40.40 / 50.27 · 2/82 · 1 |
| Collapse | — | 39.50 / 40.65 · 1/39 · 0 | 37.13 / 39.00 · 1/44 · 0 |
| Home and Discover soak | — | 42.41 / 79.78 · 73/1091 · 43 | 43.34 / 72.96 · 126/2207 · 86 |

The second starting attempt recorded 45.69 / 107.76 ms in Search and 71.45 / 149.76 ms on expansion. Warm scroll and search p99 improved in the completed runs. Playlist navigation, Home and expansion remain variable or worse. Of the final frames, 24/160 warm scroll, 144/252 Search, 92/99 expansion, 160/193 lyrics and 227/234 Queue exceeded 1/60 second. Zero frame callbacks were reported lost. Queue GPU p95 was 29.33 ms vs 0.19 ms for layout. Further player work needs to address rendering as well as main-thread load.

| Input to observable state in ms | Starting attempts | After seek | Final |
|---|---:|---:|---:|
| Activity launch to Home | 2464, 2272, 2485 | 2251 | 2444 |
| Play to session playing | 695 | 641 | 722 |
| Text injection to results | 969, 874 | 806 | 805 |
| Upward swipe to expanded controls | 1506 | 1481 | 1395 |
| Open lyrics to first lyric | blocked | 478 | 572 |
| Open queue to heading | — | 416 | 532 |

These include automated input and accessibility polling. Session start is distinct from audible output. The first-tap issue prevented original Queue and lyrics comparisons. Completed Dark runs and the 100-track Light run had zero first-tap timeouts. The Light run preceded final sheen tuning. Its expansion, lyrics and queue p95 / p99 were 84.52 / 201.65, 29.59 / 110.37 and 58.23 / 185.15 ms.

### Playback and memory

The final run navigated Home and Discover for 60 seconds and then stopped the activity for 20 seconds before resuming. Playback advanced 128.953 seconds over 129.261 seconds of monitored wall time, with index 0 and zero reported interruptions or changes in queue size. Java heap after requested GC was 16,652 → 17,560 → 17,060 KiB before the loop, after it and after resume. PSS was 162,961 → 162,387 → 153,573 KiB. Bitmap cache occupancy was 15,648 → 16,208 → 16,208 KiB. An earlier 60 + 20 second run also had no interruptions and Java heap ended 192 KiB above its starting checkpoint. These are short stability checks. They cannot exclude a slow leak, a dropped audio buffer or an issue under long thermal load.

## Saved lyrics

LyricsSearchBenchmarkTest uses mixed plain and synced fixtures with 24 repeated lines and a final marker. Times below are milliseconds. Warm p95 is sample 29 of 30 after warmup. Index retained size is a GC-based estimate. Timings exclude fixture insertion.

| Tracks | Cold before → after | Rebuild before → after | Retained MB before → after | Absent p95 | One hit p95 | All, early p95 | All, late p95 |
|---:|---:|---:|---:|---:|---:|---:|---:|
| 1,000 | 1270 → 887 | 1123 → 794 | 3.01 → 3.01 | 27.2 → 11.7 | 28.6 → 8.1 | 15.0 → 10.1 | 30.2 → 9.2 |
| 10,000 | 10613 → 7536 | 10563 → 7402 | 30.04 → 30.05 | 268.9 → 77.7 | 271.1 → 78.7 | 114.8 → 61.6 | 308.6 → 99.3 |

The literal query already has normalized word boundaries. String search avoids repeated ICU matcher resets. Plain ASCII words with single spaces after whitespace normalization can skip tokenization. Punctuation and Unicode still use the original tokenizer and offset recovery. This corpus favors the fast path. The opt-in switch remains off by default. Search checks both the term and library before presenting cached matches. No persistent index was added.

## Targeted player experiments

The [second pass on Merlin](second-pass-performance.md) adds isolated device-clock transitions, rapid query edits and accepted Media3 reorders through UI reconciliation.

### Queue and shared library index

PlayerWorkBaselineTest opens 50,000 entries ten rows from the end. The first change moved library matching off the UI thread, resolved metadata only for composed rows, used entry IDs directly and represented a preview as two indices. Only legacy tracks without IDs require occurrence counting. The preview alternates cancelled drags and rejected releases. LargeQueueStartupTest separately selects entry 997 of 1,000, moves it, checks persistence and supersedes playback.

LibraryBaselineTest measured median times of 0.484, 2.781 and 28.761 ms to construct a URI map and read the last entry at 1k, 10k and 50k tracks. Looking up the same entry in a prepared snapshot took under 0.01 ms at each size. The library worker now indexes each new snapshot once. Collections, Home, Library, the current song and the queue share it. Metadata changes produce a new snapshot. An unindexed list still works and the queue builds its fallback on a cancellable worker.

| 50k queue | Before | Lazy rows | Shared index | Shared index repeat |
|---|---:|---:|---:|---:|
| Open allocations, MB | 12.94 | 5.51 | 3.32 | 3.25 |
| Open Java heap increase after GC, KiB | 5500 | 2952 | 812 | 876 |
| Open max main heartbeat delay, ms | 840 | 627 | 524 | 503 |
| Open p95 / p99, ms | 140 / 178 | 117 / 263 | 71 / 207 | 124 / 177 |
| Open missed deadlines | 4/58 | 7/40 | 5/40 | 8/31 |
| Four drags, allocations, MB | 3.77 | 2.16 | 2.10 | 2.20 |
| Four drags, max main delay, ms | 152 | 139 | 134 | 115 |

Allocation figures are process-wide ART deltas in decimal MB, including the test harness. Forced GC happens at memory checkpoints. The index is already resident before opening, so the open delta excludes its construction. Total Java heap with the queue open was 30,894 KiB in the repeat. A separate cold indexed run had p95 / p99 of 202 / 254 ms with 9/28 misses. The Compose clock batches pointer events. Only 3–7 frames were reported for each drag stage, all late. The data supports less work and shorter main-thread stalls. It does not establish smoother queue frame tails.

### Playback progress

- For 32 position updates within one line of 500 synced lines, recomposer changes fell from 32 to 0. Allocations fell from 5.01 to 2.03 MB (2.52 MB in a repeat). A binary search picks the last equal timestamp, including on backward seeks. Only the waiting dots need continuous progress in the scrolling view. The editor retains continuous timing.
- For 12 seek progress ticks of 300 ms, recomposer changes fell from 240 to 12 and allocations from 3.21 to 2.23 MB. Misses fell from 12/12 to 3/12, frames over 50 ms from 7 to 0 and max heartbeat delay from 200 to 17 ms. These virtual-time samples measure work per tick. With 12 frames p95 and p99 both select the maximum (213 → 33 ms). The fill reads interpolated progress in drawing and the thumb in placement. Scrub preview, pending seek acknowledgment, RTL placement and accessibility actions stay in place.

### Atmosphere and compositing

The full-height sheen is transparent from 32% down. Its brush still uses the full player height, while its rectangle ends at that fade. Palette interpolation runs with the cached brushes, and fully transparent frames skip painting. Across 128 opacity steps, GPU p95 moved from 26.78 to 24.73 and 24.76 ms. Frame p95 went from 33.18 to 32.47 and 32.33 ms. This is a GPU cost reduction only. Misses were 104, 126 and 127 of 128, p99 was 53, 69 and 106 ms and process allocations were 8.75, 9.80 and 9.47 MB respectively. All runs had two frames over 50 ms. The virtual-time test waits for Compose idle at every step. These results do not imply faster visible motion.

Two alternatives were discarded.

- Reading opacity only during drawing eliminated 128 recomposer changes, but with the shorter sheen it allocated 11.24 MB, had 127 misses and GPU p95 was 24.67 ms. Retaining the scalar input cost less in this harness.
- Cropping the radial glow as well lowered GPU p95 to 21.9–22.3 ms but changed full-height pixel checksums, even with extra padding. The retained sheen-only version matched all 12 reference captures. The temporary comparison used a blue accent, Light and Dark backgrounds, heights of 200 and 700 dp and opacity values of 0.25, 0.63 and 1.0. These checks do not cover every artwork color or device.

## Trace interpretation

Perfetto on two cold 1,000-track expansion gestures showed 8 and 9 shader compilations totaling 167 and 185 ms. Main thread scheduled CPU was 533 and 586 ms, RenderThread 615 and 720 ms during 1.56 and 1.78 s of captured frames. HeapTaskDaemon ran for 83 ms on the first and was absent on the second. These spans can overlap. Shader compilation is render work, not evidence of missing ART profiles. No profile, release optimization, dependency or artwork cache policy changes were made. The track layers already consume position and opacity in graphics layers. Artwork uses cached brushes but animated size and tint can still invalidate them.

On the final pass the 65-second Perfetto recording began at fixture completion. The ring buffer omitted some early scheduling data. Stage markers were absent, so the windows use intended vsync through last frame completion, aligned via the monotonic clock snapshot. The player expansion window lasted 1.90 s, with 645 ms of main CPU, 807 ms of RenderThread CPU, 0.2 ms of heap daemon CPU and 10 shader compilations totaling 204 ms. Queue used 1,089 ms main and 1,647 ms RenderThread CPU over 4.27 s, with 12 shader compilations totaling 318 ms and no measurable heap daemon CPU. Search had 79 ms of heap daemon CPU. The release configuration already enables scoped optimization. The instrumented runs used ART speed compilation and cannot measure a profile's benefit on a fresh release install.

The initial integrated run used a retired Search placeholder. Its single recorded retry was a selector mismatch. After correcting it, two baseline attempts and one early candidate attempt remained on the expanded player after tapping Open lyrics. These incomplete stages are excluded from paired results. Subsequent measurements refresh accessibility bounds before taps on API 34+ and count first-attempt timeouts independently of retries.

The first-tap issue also reproduced in a focused gesture test. After an upward drag from Search, its field could still consume the next tap to dismiss focus. Committing expansion now dismisses this focus without clearing the query. Cancellation keeps the old behavior. A measured 1k attempt needed two taps and 2,143 ms. After the fix the first tap reached lyrics in 549 ms, then 530 ms and 478 ms in subsequent runs. Two interim runs stopped at an unreliable collapse assertion with the mini player already visible. The check now waits for the stationary Search lyrics control. Those harness failures are separate from user-visible failures.

## Search, artwork and playback controls

The first two columns used the same synthetic suite order. The repeat ran after the seek change, with artwork first. The artwork fixture exercises six tab changes, then three complete player and lyrics cycles with a controlled animation clock. Values are frame p95 / p99 in ms, followed by frames over 50 ms / total. SearchFrameBaselineTest measures result scrolling separately from query readiness.

| Interaction | Before | After shared index | Repeat before gradient tuning |
|---|---:|---:|---:|
| 1k search | 16.47 / 30.83 · 0/93 | 14.08 / 26.09 · 0/98 | 12.53 / 14.40 · 0/88 |
| 10k search | 12.99 / 23.59 · 0/87 | 12.33 / 14.17 · 0/86 | 11.70 / 15.14 · 0/90 |
| Cold artwork | 15.53 / 112.84 · 3/129 | 17.54 / 114.69 · 3/131 | 15.73 / 17.52 · 0/131 |
| Warm artwork | 11.35 / 12.01 · 0/124 | 10.80 / 12.59 · 0/120 | 12.58 / 14.00 · 0/133 |
| Tabs | 88.24 / 197.95 · 7/96 | 80.24 / 205.16 · 6/96 | 122.24 / 293.80 · 16/96 |
| Player and lyrics | 55.46 / 97.62 · 30/387 | 56.89 / 136.50 · 30/391 | 61.59 / 124.32 · 27/381 |

Broad 10k query readiness was 76, 36, 63 ms before and 77, 32, 40 ms after. The repeat took 141, 31, 33 ms. The first query remains variable. At 10k, median title sort, search index construction and warm broad matching took 18.62, 26.19 and 4.71 ms. The artwork pipeline measured medians of 60.64 ms cold, 5.72 ms from disk and under 0.01 ms in memory. Java heap went from 44,910 to 44,930 KiB across 30 seconds of playback and 9,089 KiB after disposal.

The final real-artwork rerun after sheen tuning measured 15.60 / 16.89 ms cold and 12.15 / 13.01 ms warm, with zero frames over 50 ms in either scroll. Player and lyrics measured 50.06 / 109.02 ms with 20/386 frames over 50 ms, down from 30/387 even though p99 was higher. Tabs measured 116.48 / 260.49 ms with 18/96 over 50 ms. Tab switching remains a regression risk. The differing run order and variability across repeats prevent attributing these changes to a single edit.

Warm artwork and search scrolling were much closer to the frame budget. There was no consistent evidence to enlarge the artwork cache, change clipping, drop shadows or modify gestures. Home and Discover work already has destination activity gates. The controller already projects queues asynchronously and validates visible identity during timeline changes. No new queue cache, recommendation scheduler, or media service changes were warranted.

## File guide

Changes in this pass are interleaved with earlier local work. Paths below are relative to the corresponding Rexy source sets.

- Library and navigation — `data/local/IndexedLibrary.kt`, `data/local/MusicCollections.kt`, `data/metadata/MusicMetadataRepository.kt`, `ui/app/RexyApp.kt`, `feature/home/HomeScreen.kt`, `feature/library/LibraryScreen.kt`.
- Player and search — `ui/player/RexyPlayerHost.kt`, `RexyQueueSheet.kt`, `RexyLyrics.kt`, `RexySeekBar.kt`, `ArtworkAtmosphere.kt`, `ui/components/RexySearchField.kt`, `feature/search/SearchScreen.kt`, `LyricsSearchIndex.kt`.
- Checks — `benchmark/IntegratedAppBaselineTest.kt`, `LibraryBaselineTest.kt`, `PlayerWorkBaselineTest.kt`, `feature/search/OfflineLyricsSearchTest.kt`, `ui/player/RexyPlayerInteractionTest.kt`, `ui/player/PlayerProjectionTest.kt`, `RexyQueueSheetTest.kt`, `LyricSharingTest.kt`, `LyricMomentInteractionTest.kt`, `LyricsCalibrationTest.kt`, `tools/performance/integrated_baseline.py`, `tools/performance/summarize_integrated.py`.

## Verification and reproduction

The instrumented build with vital lint and 87 unit tests passed. Separate device groups passed 36 targeted checks, 25 additional or repeated checks, and a final nine-test artwork, queue, player and seek run, plus the benchmark journeys. Coverage included rapid typing and library replacement, invalidation and restore, duplicate identity and accessible reorder actions, interrupted motion, Back, disabled Compose motion, seeking, synced lyrics, Home, Discover, Memory Radio and playback persistence. These checks used accessibility semantics and Android UI automation. A manual TalkBack walkthrough and a prolonged thermal soak remain unverified. After testing, the original user was restored and removal of only the temporary RexyPhase74 profile was verified.

Use [the isolated build and device workflow](phase-7.4-whole-app-performance.md#baseline-and-reproduction) with `--counts 1000 --appearance Dark --soak 60 --background 20`. The original partial runs and early focused measurements are represented by their recorded summaries. Raw samples from the resumed runs are in `docs/performance/pre-release-*.txt.gz`. The dark file is the untraced control. The player file is the focused run before sheen tuning. The Light file uses 100 tracks. The traced file contains the final 1,000-track FrameMetrics records. The Perfetto system trace is excluded.

```sh
python3 tools/performance/summarize_integrated.py docs/performance/pre-release-*.txt.gz
```
