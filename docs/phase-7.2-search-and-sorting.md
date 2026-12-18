# Rexy Phase 7.2 Search and sorting

## Profile and changes

The pre-change profile sampled the production broad-search and title-sort helpers on the Redmi Note 9 with 5,000 synthetic tracks. Four operations per workload ran on a worker, sampled at approximately 11 ms intervals. In broad Search, 259 of 324 samples were in the title display getter under sorting, and another 12 were elsewhere in sorting. In title sort, 249 of 251 samples were in the title display getter under sorting. The getters invoked tag validation before checking whether enriched fallback metadata existed. The comparator repeatedly fetched display values and Search also lowercased the titles on each comparison. This stack sample identifies where time accumulated. It is not an allocation trace. [Pre-change samples](performance/phase-7.2-profile.txt)

The comparator instance was created once per sort. Its key lookups could still allocate normalized strings and tag-validation sets on each comparison. Search already scored each track once per query, then walked the source again for artist matches, grouped the filtered tracks and allocated scored pairs. Index construction now handles the reusable artist and title ordering once per snapshot, and a query reduces its results directly into relevance buckets.

Search now builds one index for the current library snapshot. It reads display fields and lowercases searchable strings once, stores tracks in stable lowercase-title order, and groups the original artist names once. A query assigns each track its original relevance score and emits all matches in score and title order. Artist results retain the original Unicode-aware ignore-case matching, group counts, case-sensitive grouping and exact-name exclusion. A new library snapshot invalidates the index. Cancellable index and query work runs on the Default dispatcher, and playback still checks results against the latest authorized library.

Library title, artist and album sorts extract their comparison keys once per input. They preserve the original case-insensitive comparator and stable tie order. Songs, favorites and collection ordering run on the Default dispatcher. Song sections are constructed with their order on the same worker. Existing displayed rows can remain visible while a new order is prepared, and actions use the current published order. Display getters bypass raw-tag validation when no enriched fallback is available.

## Method

The [Phase 7.1 baseline](phase-7.1-performance-baseline.md) supplies every before value. Both runs use the same synthetic fixtures, Redmi Note 9 on Android 16, and isolated non-debuggable benchmark configuration with R8 disabled. Both timings use medians with seven samples through 10,000 tracks and three at the two largest sizes. The cold Search kernel includes index construction. The warm kernel uses an index already resident in the Search session. The UI publication measurement starts at a Compose query state write and ends when results publish. It includes test polling and scheduling. Its three samples can reuse the index after the initial query.

Java heap estimates use requested GC and measure the incremental retained index in the benchmark process. They are approximate, with greater noise at small sizes. The index holds one projection proportional to the current library and retains neither indexes for old libraries nor a history of query results. Playback, artwork, database and scroll benchmarks remain Phase 7.1 reference data.

## Results

| Tracks | Narrow Search before → cold after (ms) | Broad Search before → cold after (ms) | Title sort before → after (ms) | Warm narrow / broad (ms) | Search publication before → after (ms) | First publication after (ms) | Index retained (KiB) |
| ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 100 | 5.67 → 1.50 | 18.31 → 0.80 | 12.51 → 0.38 | 0.29 / 0.24 | 122.71 → 37.70 | 46.07 | 24 |
| 1,000 | 50.33 → 2.80 | 239.92 → 2.19 | 181.32 → 1.43 | 0.43 / 0.40 | 523.04 → 37.33 | 60.95 | 160 |
| 5,000 | 244.30 → 11.59 | 1,505.99 → 10.89 | 1,209.21 → 7.89 | 1.35 / 2.25 | 1,627.20 → 34.22 | 102.14 | 644 |
| 10,000 | 480.11 → 24.70 | 3,304.74 → 34.50 | 2,664.63 → 19.23 | 3.90 / 5.03 | 3,133.57 → 57.26 | 78.01 | 1,272 |
| 25,000 | 1,177.33 → 82.40 | 8,912.02 → 82.72 | 7,360.03 → 63.07 | 10.63 / 12.38 | 8,374.54 → 75.71 | 312.08 | 4,204 |
| 50,000 | 2,332.34 → 163.79 | 18,430.20 → 168.92 | 15,226.27 → 151.52 | 20.35 / 23.20 | 18,155.27 → 135.70 | 310.38 | 6,280 |

[Raw optimized device samples](performance/phase-7.2-device-samples.txt)

The Search publication median meets both targets. The first 5,000-track publication in this run was 102.14 ms, and the first 50,000-track publication was 310.38 ms. The 50,000-track index retained about 6.1 MiB of additional Java heap, sampled after GC. This covers one device and a synthetic fixture. Real libraries with more enriched tags and more distinct artist and album names may have different costs.

## Reproduction

Build and verify the isolated APKs using the [Phase 7.1 procedure](phase-7.1-performance-baseline.md#reproduction). Run the connected tests with the same build flags and the following runner arguments.

```text
-Pandroid.testInstrumentationRunnerArguments.class=com.rex.rexy.benchmark.LibraryBaselineTest#syntheticLibraryWork,com.rex.rexy.benchmark.SearchFrameBaselineTest#syntheticSearchAndScroll
-Pandroid.testInstrumentationRunnerArguments.baselineMetrics=memory,search_index,warm_search_narrow,warm_search_broad,search_narrow,search_broad,title_sort
-Pandroid.testInstrumentationRunnerArguments.baselineSkipScroll=true
```

The raw log entries tagged `RexyBaseline` contain individual measurements.

## Verification

All 73 JVM tests and 15 isolated Android regression tests passed on the final build. The Android suite covered relevance and stable tie parity, Unicode matching, cancellation, fast query replacement, metadata refresh, stale-library playback guards, the sort menu, and scroll restoration after artist and album renames. Both six-size benchmark cases completed. The final regression run included the scroll restoration fix and the corrected large-search fixture with distinct track URIs. The measured Search, index, title-sort and publication paths are the same across those two runs.
