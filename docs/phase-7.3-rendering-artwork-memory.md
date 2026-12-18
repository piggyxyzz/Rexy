# Rexy Phase 7.3 rendering, artwork and memory

Baseline source `16e1630`. The isolated, non-debuggable benchmark variant uses the Phase 7.1 build configuration with R8 disabled. Network lyrics and MusicBrainz lookup are disabled for the test. The Redmi Note 9 ran Android 16 with a 1080 × 2340, 60 Hz display. The battery sensor read 21.0 °C before baseline work and 21.5–21.7 °C around the comparison run. Each build ran the identical two-test suite once for the reported comparison. [Phase 7.1 baseline](phase-7.1-performance-baseline.md), [Phase 7.2 search and sorting](phase-7.2-search-and-sorting.md).

## Workloads and measurement

- The loader uses 24 MP3s and the rendering test uses 48 MP3s in the isolated app’s private cache. Deterministic images are embedded as ID3 APIC frames in real MP3 audio. The covers use 320, 768 and 1,600 pixel long edges, square and 2:1 aspect ratios, and JPEG and PNG encodings. The fixture sizes are about 11.7 MiB and 23.4 MiB. These workloads are distinct from the synthetic 50,000-track Search experiment.
- The loader records 24 serial samples at the 256-pixel tier for cold extraction, memory hits, disk hits after trimming bitmap memory, and a source invalidation followed by revision resolution. It also records 12 cold pairs with two concurrent clients per pair. The stage probe separately times extraction, bounds plus sampled decode, final scaling, and writing a lossless WebP to a temporary file. The stage probe measures those operations in isolation and approximates their contribution to the production path.
- The rendering test uses Rexy’s Search rows, Songs screen, tab transitions, player host, and lyrics transitions. It samples four real-time swipes per scroll condition, six tab changes, and three open–lyrics–close cycles. Tab and player animations advance in frame steps paced at 16 ms, so device frame metrics include test pacing and are useful for comparisons within this harness. They are not production jank rates. The warm scroll revisits the same range. Cold frame sampling begins after the list appears and primarily captures incoming rows.
- The playback soak runs a muted, repeating real MP3 through ExoPlayer for 30 seconds after the interactions and feeds progress into the player. Samples record post-GC managed heap, native allocator bytes, and process proportional set size. They are point measurements from one instrumentation process, rather than a dominator tree or a long-duration leak test. Bitmap cache bytes provide a separate measure of retained decoded artwork. Compose’s recomposer change count reports change-applying passes for the test process, with no attribution to individual composables.
- A burst of 12 same-source, same-tier requests cancels six callers and checks that the six remaining callers share the same bitmap. Fast swipes and repeated tabs also exercise effects entering and leaving composition. Diagnostic hit counters count observed hits and can include multiple lookups per row. The serial pass has a known 24-request denominator. The UI workload does not attempt to fill either cache to its eviction limit.

## Why the change is limited to thumbnail writes

The existing bitmap tiering and sampled decode already scale pixels to the requested target. Same-source request sharing collapsed the overlapping burst to one extraction and decode. A resident bitmap avoided repeat extraction during the warm scroll, while exact source revisions continued to guard cache reuse after library changes. The bitmap LRU uses one-twelfth of the VM heap allowance clamped to 4–32 MiB. The disk LRU is bounded at 64 MiB and 1,600 entries. There was no basis for raising cache limits, changing sampling quality, or restructuring Compose animation state.

The cold stage probe identified a measurable lossless encode cost while the disk-cache monitor was held. Encoding also held the reader’s disk-write lock, serializing otherwise independent thumbnail work. Thumbnail encoding now writes a private temporary file outside the cache monitor. Only validation, atomic publication, bookkeeping and eviction hold that monitor. Clearing the cache or changing the artwork cache epoch prevents an encoder already in flight from publishing its old result. Decode tiers, pixels, compression format, cache budgets, request coalescing and worker limits use the same paths. Up to the existing two artwork workers and one optional large-thumbnail writer can prepare separate temporary files concurrently.

## Device results

Artwork times in milliseconds. For the pairs, a sample ends when both loads finish. Percentiles use nearest rank. [Baseline samples](performance/phase-7.3-before.txt), [comparison samples](performance/phase-7.3-after.txt).

| Artwork workload | Samples per build | Baseline median / p95 | Comparison median / p95 |
| --- | ---: | ---: | ---: |
| Serial cold request | 24 | 63.21 / 158.32 | 69.17 / 187.76 |
| Warm memory | 24 | <0.01 / 0.02 | <0.01 / 0.03 |
| Warm disk | 24 | 5.80 / 7.15 | 5.36 / 6.27 |
| Resolve unchanged revision after invalidation | 24 | 0.47 / 0.86 | 0.22 / 0.81 |
| Cold pair | 12 | 169.91 / 226.23 | 177.28 / 259.00 |
| Embedded extraction probe | 24 | 26.78 / 86.47 | 26.32 / 70.82 |
| Sampled decode probe | 24 | 15.09 / 79.01 | 15.01 / 78.95 |
| Final resize probe | 24 | 1.93 / 2.05 | 1.93 / 2.07 |
| Lossless WebP encode and file write probe | 24 | 17.32 / 18.28 | 17.16 / 18.78 |

Total time for the 12 cold pairs fell from 1,962 to 1,894 ms, while their tail latency increased. The serial cold tail also increased. This run verifies neither a general cold throughput gain nor a tail-latency gain. The concurrency regression isolates the specific improvement: a cached read can complete while a different thumbnail is still encoding. Both builds recorded 24 of 24 hits in the warm memory and disk passes, and 24 of 24 memory hits after resolving unchanged revisions. Warm scrolling required zero new extractions or decodes. No eviction occurred in these fixtures. Existing capacity and LRU tests cover eviction separately.

| Rendered interaction | Frames before / after | Baseline median / p95 ms | Comparison median / p95 ms | Frames over 16.67 ms before / after |
| --- | ---: | ---: | ---: | ---: |
| Cold-cache scroll | 144 / 135 | 11.39 / 18.47 | 10.66 / 17.22 | 13.2% / 7.4% |
| Warm-cache scroll | 148 / 136 | 9.56 / 14.94 | 9.65 / 17.44 | 0.7% / 6.6% |
| Tab navigation | 96 / 96 | 12.92 / 143.06 | 12.62 / 124.24 | 30.2% / 29.2% |
| Player and lyrics cycles | 387 / 387 | 21.72 / 54.38 | 21.50 / 46.42 | 86.0% / 87.3% |

The cold scroll capture included 10 extractions before and six after, despite identical gestures. Tab navigation required zero extractions and recorded 36 recomposer changes on each build. The player and lyrics cycles recorded one extraction, one accent analysis and 280 recomposer changes on each build. Tab and player tails warrant isolated tracing. The aggregate Compose counts and frame metrics do not attribute those tails to artwork, a specific composable, or the animation code. The Phase 7.1 Search p95 of 12.88 ms came from 50,000 synthetic metadata rows and is a separate workload.

| Memory checkpoint | Baseline managed / native / PSS MiB | Comparison managed / native / PSS MiB |
| --- | ---: | ---: |
| Before repeated navigation | 6.8 / 24.1 / 78.6 | 6.8 / 20.7 / 77.3 |
| After repeated navigation | 8.1 / 25.2 / 83.7 | 8.1 / 25.0 / 82.7 |
| Playback start | 43.4 / 37.5 / 132.4 | 43.4 / 37.1 / 131.6 |
| After 30 seconds of playback | 44.1 / 34.8 / 131.9 | 44.1 / 34.8 / 131.4 |
| After player disposal | 8.9 / 33.3 / 107.7 | 8.9 / 33.0 / 107.3 |

Decoded bitmap residency matched across builds, including 5.25 MiB after the 24-track loader passes and 3.70 MiB after the player transitions. The change lets multiple existing workers hold encoder scratch buffers and temporary files at once. The point samples do not measure those transient peaks. Post-disposal PSS stayed above the pre-navigation reading in both builds. Object ownership and long-duration retention remain unmeasured.

## Verification

- The two non-debuggable artwork benchmarks passed on the Redmi Note 9 at baseline and again with the cache change.
- All 74 JVM tests passed. The cache suite exercises reads while an encoder is blocked, clearing during an in-flight write, LRU eviction, partial writes, request sharing and cancellation of obsolete work.
- All seven selected connected regressions passed on the isolated debuggable variant. They cover persistent thumbnail reuse, full-size artwork, revision correctness, memory pressure, source association as tracks change, and player and lyrics interactions.
- Both device configurations were verified to target `com.rex.rexy.instrumented` from `com.rex.rexy.instrumented.test`, with backup disabled. The personal installation was untouched.

## Follow-up priorities

1. Trace cold extraction and sampled decode against actual storage and a larger variety of embedded covers. Repeat the latency runs across process launches before deciding whether to change either stage.
2. Capture system frame timelines and per-composable traces around tabs and player/lyrics transitions, where this harness saw the largest tails even with little or no extraction.
3. Measure transient native encoder allocations, force cache eviction with a larger fixture, and run a longer playback/navigation soak with heap snapshots at fixed milestones.

## Reproduction

Use the Phase 7.1 build command and manifest verifier. To reproduce the before run, apply the benchmark test source to a separate checkout of `16e1630`. For the after run, use the same test with the artwork cache change. Run the test class below through `:app:connectedInstrumentedAndroidTest` with `-PrexyPerformanceBaseline`, `-PrexyMusicBrainzContact=`, and the verified instrumentation APKs. Capture lines tagged `RexyArtworkBench` from the connected test logs for each build. The benchmark creates and removes only private fixtures belonging to the isolated test app.

```text
-Pandroid.testInstrumentationRunnerArguments.class=com.rex.rexy.benchmark.ArtworkRenderingBaselineTest
```
