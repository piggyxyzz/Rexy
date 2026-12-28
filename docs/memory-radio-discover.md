# Memory Radio in Discover

Discover shows Memory Radio above Most Played and its recommendation rails. Your moments plays newest first. Looking back plays moments from before the current local calendar month, oldest first. This month plays the current month newest first when it is a distinct subset. A single playable moment gets one card, while Shuffle memories appears from three playable moments and randomizes on each new launch.

The shared catalog observes timestamped rows in Room, MediaStore changes, storage events, and file identity changes. It indexes song identities and validates duration once per referenced source per library revision. Collection ordering, artwork selection, and duration totals run off the main thread. Cards use Rexy’s shared atmospheric surface and cached local artwork loader.

Discover passes a collection identity and ordered memory IDs to the existing clipped playback engine. The engine reads the latest saved rows at launch and validates files again when Media3 opens them. An active queue keeps its original moment IDs and order as the catalog changes. Collection switches share one saved ordinary queue, which is restored paused when radio exits. The service supplies note excerpts to the local player and synchronized lyrics without publishing the text in MediaSession media items.

## Changed files

- Discover UI and collection rules live in `MemoryRadioSection.kt`, `MemoryRadioCollections.kt`, `DiscoverScreen.kt`, and `RexyApp.kt`.
- Catalog observation, source preparation, and transport integration live in `SongMemoryStore.kt`, `MemoryRadioCatalog.kt`, `MemoryRadio.kt`, `RexyPlaybackController.kt`, and `RexyPlaybackService.kt`. `QueueStartupProfile.kt` records the catalog and startup stages.
- `RexyPlayerHost.kt` and `RexyLyrics.kt` show the current moment’s note. `MemoryRadioDiscoverTest.kt` and `MemoryRadioCollectionsPlaybackTest.kt` cover the new behavior alongside the existing playback and lyrics UI tests.

## Device benchmark

Measured on a Redmi Note 9 running Android 16, using the isolated instrumented build and synthetic WAV fixtures. Catalog generation runs from observing the newly seeded Room rows to generating the cards’ data. Playback startup runs from selecting the collection to actual Media3 playback and the matching collection identity reaching the controller. The five startup samples include the first launch and four switches.

| Indexed songs | Fixture sources | Playable moments | Catalog generation | Median playback startup | Startup range |
| ---: | ---: | ---: | ---: | ---: | ---: |
| 35 | 3 | 6 | 168 ms | 269 ms | 248–332 ms |
| 92 | 60 | 1,200 | 2.92 s | 2.72 s | 1.70–3.78 s |

At 1,200 moments, cached catalog resolution took 11–40 ms across the five launches and Media3’s main-thread timeline application took 290–391 ms. The benchmark covers one phone and two fixture sizes. The larger queue still has a visible startup delay. A note is a snapshot from the time the collection starts, so editing it affects the next launch.

## Verification

All 81 JVM tests and 33 connected Android tests passed. Device coverage included calendar and clip boundaries, playable counts and duration, reactive edits and restored Room rows, unavailable and changed files, same-song and cross-song moments, rapid switches, empty ordinary queues, note privacy, and Discover navigation and accessibility semantics in Light and Dark. The two-process cold-restart check also passed and restored the paused ordinary queue at its saved position.

The installed artifacts targeted `com.rex.rexy.instrumented` and `com.rex.rexy.instrumented.test`. Both APK IDs and the merged instrumentation target were checked before running, and Android backup was disabled for the isolated app.

## Phase 4 · Déjà Vu

On This Day matches the local month and day of a moment’s saved timestamp in a previous year. A February 29 moment returns on February 29. Right Now matches the current Morning, Afternoon, Evening, or Night period on earlier local dates. Its Night card is titled After Hours. Both cards use the device’s current timezone to interpret saved timestamps and offer up to 12 playable moments, newest first. Empty cards and cards with the same set of moments as another visible collection are omitted. Contextual cards appear after Your moments, with On This Day first when both qualify.

Discover combines the existing catalog with a clock that runs while the page is visible and the activity is resumed. The clock wakes at the next local midnight, time-of-day boundary, or timezone offset transition. Clock and timezone broadcasts and a return to Discover trigger a fresh reading. Recommendation refreshes use the already resolved catalog. Playback still reads the selected IDs and validates the source through the existing Memory Radio path.

Contextual playback IDs distinguish dates, time periods, and timezones. The displayed cards refresh independently of an active queue. Selecting a new context starts its own queue, and exiting Memory Radio restores the original ordinary queue paused. Memory Radio uses local saved timestamps. The save-time timezone is unavailable, so a timezone change can reclassify a past moment.

On a Redmi Note 9 running Android 16, the median time to generate all cards from an already resolved catalog was 1.2–3.9 ms for 48 moments, 4.9–7.1 ms for 1,200 moments, and 43–74 ms for 12,000 moments. The ranges cover medians from 25-sample runs with sparse and dense contextual matches. The slowest 12,000-moment sample across both runs took 160 ms. These synthetic measurements cover collection generation off the main thread. They exclude reading saved rows, validating audio, and starting playback.

All 85 JVM tests and 38 distinct isolated device tests passed across the final runs. Both phases of the cold-restart test passed. Clock tests used injected time for manual adjustments and timezone changes. Device tests covered Light and Dark accessibility semantics, contextual queue switching, source availability, note privacy, listening history isolation, and ordinary queue restoration. Both isolated APK IDs, the runner target, and the disabled backup flag were verified before instrumentation.
