# Player transitions, queue moves and rapid Search on Merlin

Measured on 2026-12-30 with the Redmi Note 9 (merlinx), 1080 × 2340, 60 Hz and 1× animator scale. The reference was `1d9541d`. Both sides used the isolated non-debuggable app, ART speed compilation and the same test code. Android backup remained disabled. The performance tests used generated artwork and local audio fixtures. The starting and layered Dark traced runs began at battery temperatures of 24.7 and 25.2 °C.

## Decision

Keep the Search and indexed tag-edit changes. Keep the player, artwork and seek bar from `1d9541d`. The player experiments reduced some CPU costs, but neither improved overall warm frame pacing consistently.

In the historical tables and raw filenames below, **before** is the checkpoint and **after** is the experimental player with layered offsets plus Search and tag edits. **Plain** uses the same experiment with direct relative placement for the cover and labels. **Kept** is the final build with the checkpoint player.

| Untraced warm frames | Median ms | p95 ms | p99 ms | Missed deadlines | Over 50 ms |
| --- | ---: | ---: | ---: | ---: | ---: |
| Checkpoint | 24.45 | 66.70 | 97.08 | 185/1,646 | 160 |
| Layered | 23.36 | 71.83 | 101.15 | 182/1,657 | 161 |
| Plain | 23.32 | 71.49 | 109.76 | 190/1,666 | 177 |

Each row pools raw frames across expansion, lyrics, Queue and collapse in four runs, two per appearance. Checkpoint and layered ran Dark then Light with Search, then Light and Dark without Search. Plain ran player-only in Light, Dark, Dark, Light order after a break at 23.9–24.3 °C. Warm expansion p95 was 77.70, 85.74 and 84.45 ms respectively. Queue p95 was 70.99, 77.87 and 90.77 ms. The order and process history differ, so the small differences between variants cannot be attributed to layer count alone.

## Retained build on Merlin

These comparisons use one untraced Dark run and one untraced Light run per build, each with rapid Search and the player sequence. They exclude player-only repeats. No FrameMetrics records were reported lost in the retained runs.

| Rapid Search | Dark checkpoint → kept | Light checkpoint → kept |
| --- | ---: | ---: |
| Frames over 50 ms / total | 74/149 → 22/113 | 74/156 → 29/109 |
| Missed deadlines | 66 → 43 | 62 → 48 |
| p95 ms | 149.16 → 131.34 | 142.90 → 122.57 |
| Recomposer changes | 149 → 99 | 156 → 94 |
| Process allocations MB | 43.13 → 29.58 | 43.23 → 20.44 |

Warm player p95 across both appearances went from 62.94 to 57.28 ms. The individual stages were mixed. Expansion went from 70.41 to 71.27 ms, lyrics from 28.18 to 29.98 ms, Queue from 69.72 to 54.97 ms and collapse from 46.56 to 45.56 ms. The player code is unchanged, so treat these differences as run variation.

All ten Media3 moves passed on the retained build. Median / maximum times in ms were 33 / 123 for the call, 584 / 1,581 for Compose application and 774 / 1,901 for verified order. The two drags verified in 1,608 and 748 ms. Peak main heartbeat delay was 381 / 752 ms. The log recorded 22 projections at 41 / 91 ms, including three during the first accessibility move and three during the first drag. The slower worst case and extra projections make the lower median insufficient evidence of a queue speedup.

## Where the time went

The existing integrated Perfetto recording showed heavy first-use RenderThread work, including 204 ms of shader compilation during expansion and 318 ms during Queue. The focused trace below separates first use from three subsequent passes. The main thread used more scheduled CPU than RenderThread across the warm transitions. Expansion and Queue also had substantial GPU tails. In the starting untraced Dark run their warm GPU p95 values were 55.79 and 43.73 ms, compared with 0.27 and 0.15 ms in Android's layout metric.

| Dark traced stage | Main CPU ms before → after | RenderThread CPU ms before → after |
| --- | ---: | ---: |
| First expansion | 307 → 318 | 157 → 122 |
| First lyrics | 430 → 390 | 194 → 212 |
| First Queue | 576 → 513 | 337 → 301 |
| First collapse | 266 → 262 | 113 → 111 |
| Three warm expansions | 982 → 860 | 396 → 386 |
| Three warm lyrics cycles | 945 → 819 | 467 → 501 |
| Three warm Queue cycles | 1,334 → 1,222 | 787 → 732 |
| Three warm collapses | 810 → 773 | 321 → 309 |
| Rapid Search | 4,362 → 2,392 | 500 → 448 |

These are totals across the recorded frame windows. They include accessibility polling. First expansion shader time varied from 51.7 to 13.3 ms and first Queue from 43.9 to 11.4 ms. Driver cache differences can contribute to those results. Perfetto lacked named Compose slices on this device even with the isolated app marked profileable. Separate stack sampling found player controls, artwork, composition and placement active during motion. It did not establish a per-composable CPU breakdown.

The player experiment separated the surface from a restartable content scope. It deferred artwork and label placement, scale, shadow and opacity reads, observed interaction thresholds, bypassed constraint subcomposition for explicit artwork sizes and moved seek thumb travel into placement. The plain variant used `placeRelative` to avoid adding graphics layers to already layered content. Both kept the original gestures and geometry. The retained player still uses the checkpoint’s bounded atmosphere sheen, fast lyrics lookup, asynchronous queue projection, lazy row metadata and optimistic drag preview.

## Frame pacing of the layered experiment

`TransitionBaselineTest` uses the device clock with a paused player and 12 embedded covers. An open request expands the mini player. Accessibility actions open lyrics and Queue, and Back closes them and collapses the player. The lyrics journey measures the panel transition with automatic fetching off. It does not exercise timed scrolling. “First” means the first cycle in that process. “Warm” pools the next three cycles. These untraced runs followed a traced Dark pass. The field order is **p95 / p99 ms · missed / known deadlines · frames over 50 ms**.

| Stage | Dark before | Dark after | Light before | Light after |
| --- | ---: | ---: | ---: | ---: |
| Rapid Search | 149.16 / 210.96 · 66/149 · 74 | 132.09 / 191.50 · 44/114 · 22 | 142.90 / 198.57 · 62/156 · 74 | 152.22 / 188.79 · 44/112 · 23 |
| First expansion | 107.57 / 130.50 · 8/22 · 10 | 106.02 / 147.36 · 4/21 · 8 | 200.38 / 200.38 · 6/17 · 10 | 102.11 / 133.95 · 5/21 · 7 |
| First lyrics | 47.04 / 57.43 · 3/40 · 2 | 38.27 / 58.28 · 3/42 · 2 | 41.79 / 50.33 · 3/40 · 1 | 35.97 / 61.30 · 3/42 · 2 |
| First Queue | 89.13 / 116.85 · 8/49 · 10 | 74.00 / 123.74 · 4/53 · 6 | 137.27 / 152.18 · 6/47 · 8 | 75.09 / 128.31 · 6/49 · 8 |
| First collapse | 65.73 / 69.74 · 3/20 · 3 | 50.44 / 51.57 · 3/21 · 2 | 45.05 / 47.61 · 3/21 · 0 | 57.48 / 67.08 · 2/20 · 4 |
| Warm expansion | 75.46 / 88.10 · 18/79 · 25 | 83.32 / 90.30 · 19/80 · 24 | 61.48 / 77.53 · 16/84 · 19 | 90.89 / 97.06 · 19/79 · 24 |
| Warm lyrics | 27.60 / 28.67 · 8/115 · 0 | 28.51 / 31.63 · 9/113 · 0 | 28.91 / 30.75 · 6/116 · 0 | 28.51 / 29.67 · 7/118 · 0 |
| Warm Queue | 79.99 / 98.90 · 15/157 · 18 | 83.68 / 103.20 · 13/160 · 16 | 53.30 / 69.80 · 10/158 · 8 | 42.52 / 77.60 · 9/163 · 6 |
| Warm collapse | 47.05 / 68.54 · 7/63 · 3 | 43.87 / 45.97 · 5/67 · 0 | 44.32 / 64.11 · 6/65 · 2 | 45.49 / 57.99 · 6/65 · 2 |

## Rapid Search and tag edits in the layered experiment

The test starts with 10,000 matches and makes 30 query changes with 80 ms between main-thread submissions. A blocked main thread lengthens the input sequence. This measures the results pipeline and excludes keyboard delivery. In a separate sample, 27 stacks hit `LocalSong.hashCode` and 24 hit `SearchContentState.hashCode` through the list. The animation target now uses a remembered identity. Pending edits retain inert metadata rows for the same library. Playback and artist actions require current results. Lyrics still require a matching term and index. A changed term resets the results position when its matches arrive. A test checks that the list's semantics node survives consecutive matching edits.

Untraced Dark search allocations fell from 43.13 to 22.33 MB and Light from 43.23 to 22.26 MB. These are process-wide ART deltas including test overhead. Recomposer changes went from 149 to 98 and 156 to 95 respectively. Frames above 50 ms fell from 74 to 22 in Dark and 74 to 23 in Light. Long stalls remain, including a higher p95 in Light.

The old tag callback mapped the library to a plain list on main. An equal rescan could leave that list in Compose state and force consumers to rebuild URI maps. The raw snapshot is now typed as `IndexedLibrary`. The edit and index are prepared on a worker and published only if the old snapshot is still current and music access remains granted. The authoritative rescan still runs. An isolated check covers URI replacement, untouched entries, snapshot immutability and absent paths.

## Accepted Media3 reorders in the checkpoint and layered builds

`AcceptedQueueMoveTest` builds a real 10,000-item Media3 queue with unique titles and URIs backed by one local test file. It starts at entry 9,990, pauses playback, opens Up Next, and performs two rounds of five moves. Each round uses four accessibility actions and one two-row drag. A rejected call fails the benchmark. Each move must preserve the selected entry and match the full expected sequence of entry IDs. The test also checks relative on-screen row positions. The earlier 50,000-row cancellation and rejection probe remains separate.

| Elapsed ms, median / maximum | Before | After |
| --- | ---: | ---: |
| Controller move call | 32 / 89 | 32 / 178 |
| Worker projection per snapshot, 20 snapshots | 49 / 105 | 41 / 77 |
| Submission to Compose applying the selected entry and index | 750 / 877 | 670 / 849 |
| Submission to verified row order | 931 / 1,116 | 877 / 1,210 |
| Peak main heartbeat delay per move | 498 / 651 | 464 / 627 |

Each side had ten accepted moves. The two drag verification times were 1,003 and 783 ms before, 731 and 782 ms after. The submission clock starts at the callback, after the drop animation. The frame stage includes input and settle. Verification includes polling, test synchronization, layout and semantics queries. These are distinct checkpoints and their durations overlap. The full sequence comparison happens after timing. The test does not wait for durable database completion. The separate 1,000-item startup test checks persistence.

The Compose test clock batches input. All 14 before and 19 after move frames missed their deadlines. These small counts cannot establish a frame-rate improvement. The worst callback and verification times grew. The controller, service and projection algorithms did not change. Two projections per move and substantial main-thread stalls remain worth investigating separately. No queue cache or speculative timeline replacement was added.

A controlled queue test also holds the authoritative update back, changes appearance and playback, then publishes the accepted order. It checks that cancellation and rejection restore the old row, that the accepted preview stays put, and that the subsequent accessibility action uses the new index.

## Verification

The isolated build with vital lint, 87 JVM tests and a final 43-test device group passed. Device coverage included Back during expansion, re-grabbing and cancelling lyrics, sheet interruption, disabled motion, seek and reorder semantics, duplicate entries, the 50,000-row cancellation and rejection probe, playback persistence, artwork retention, Search focus, scroll, library replacement and lyrics invalidation. Light and Dark ran with Android accessibility automation for transitions. Manual TalkBack, a real-time 50,000-item Media3 move, and a prolonged thermal soak remain unverified.

## How to reproduce

Use the [isolated APK workflow](phase-7.1-performance-baseline.md#reproduction) with `-PrexyPerformanceBaseline -PrexyMusicBrainzContact=`. For the reference, copy the final `TransitionBaselineTest.kt`, `AcceptedQueueMoveTest.kt`, `ArtworkRenderingBaselineTest.kt` and isolated manifest to a checkout of the starting revision. The reference uses production sources from `1d9541d`. Use in-place installs of just the verified app and test APKs. The tests create files in the isolated cache and require no media permission, library seeding, personal package changes or secondary user.

```sh
python3 tools/performance/device_baseline.py --sdk "$ANDROID_HOME" || exit 1
adb install -r app/build/outputs/apk/instrumented/app-instrumented.apk
adb install -r app/build/outputs/apk/androidTest/instrumented/app-instrumented-androidTest.apk
adb shell cmd package compile -m speed -f com.rex.rexy.instrumented
```

Start a separate `adb logcat -T 1 -v threadtime RexyBaseline:I '*:S'` capture per invocation. Keep the phone awake and unlocked. For the traced run, start Perfetto a second before instrumentation with [integrated_trace.pbtxt](../tools/performance/integrated_trace.pbtxt) and set the duration to 45 seconds. Pull the resulting trace locally. Run Dark with tracing, then Dark and Light without tracing. Measure accepted moves in a separate process. For the player-only repeat use `TransitionBaselineTest#playerTransitions` in Light and then Dark, with no trace.

```sh
run_isolated() {
  python3 tools/performance/device_baseline.py --sdk "$ANDROID_HOME" || return
  adb shell am instrument -w -e class "com.rex.rexy.benchmark.$1" \
    -e integratedAppearance "$2" -e reorderSize 10000 \
    com.rex.rexy.instrumented.test/com.rex.rexy.IsolatedInstrumentationRunner
}
run_isolated TransitionBaselineTest Dark
run_isolated TransitionBaselineTest Light
run_isolated AcceptedQueueMoveTest Dark
python3 tools/performance/summarize_integrated.py docs/performance/second-*.txt.gz
for variant in before after; do
  python3 tools/performance/summarize_integrated.py --pool-warm docs/performance/second-{dark,light}*-$variant.txt.gz
done
python3 tools/performance/summarize_integrated.py --pool-warm docs/performance/second-plain*.txt.gz
python3 tools/performance/summarize_integrated.py --pool-warm docs/performance/second-{dark,light}-before.txt.gz
python3 tools/performance/summarize_integrated.py --pool-warm docs/performance/second-kept{dark,light}.txt.gz
python3 tools/performance/transition_trace.py run.samples run.pftrace --processor /path/to/trace_processor
```

FrameMetrics uses nearest-rank percentiles and the Android deadline when available. Each measurement includes a 500 ms settling window. The Perfetto helper uses the instrumented PID from logcat and aligns intended vsync through the last completion against the monotonic clock snapshot. It keeps each pass separate before summing scheduled CPU. Use it for a continuous awake run with no suspend or trace wrap. CPU spans overlap across threads. FrameMetrics layout time alone misses work Compose performs inside frame callbacks. Raw samples live in `docs/performance/second-*.txt.gz`. System traces stay local.
