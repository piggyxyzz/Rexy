# Library navigation animation audit

## Motion specification

All six Library destinations already used one `AnimatedContent` transition, in both directions. They inherit Library → Playlists’ 300 ms enter slide, 250 ms exit slide, 260 ms fade in and 220 ms fade out. Both slide and fade use Compose’s `FastOutSlowInEasing`. Slides cover one fifth of the page width, or 216 px on the Redmi. The outgoing slide opposes the incoming slide, and Back reverses both offsets. The incoming alpha runs from 0 to 1 and the outgoing alpha from 1 to 0.

[DetailTransition.kt](../app/src/main/java/com/rex/rexy/ui/navigation/DetailTransition.kt) now supplies those timings to equivalent full-page Home, Settings and Discover routes. Those routes previously used 260/220 ms slides and 220/190 ms fades. The 20 dp tab switch, the floating footer spring, Search and Discover content changes, player sheets, and Now Playing keep their own motion.

## Device and method

The Redmi Note 9 ran the same-signed `com.rex.rexy` debug builds at 1080 × 2340, 60 Hz and animator scale 1×. The library held 32 songs, 11 albums, 23 artists and four playlists. Each route was opened and closed four times per build in the unrecorded frame-timing pass. The visual pass used the first two complete recorded cycles per route and build. The first visit followed a process restart and a settled Library overview. The other visits reused that process. The cold visits retain the device’s disk caches and app data.

The visual measurements use device-clock timestamps for synthetic touch release and the matching screen recording frames. “Visible” means the first identifiable incoming title or detail Back control. “Settled” means the incoming title holds its final horizontal position within one recording pixel and approximately its final opacity. This measures page motion. Row and artwork loading and the footer spring can continue independently. The timing table uses the first cold and first warm samples for each route. Screen recording adds overhead and can omit intermediate frames.

The unrecorded pass uses Android’s `dumpsys gfxinfo … framestats`. Main-thread frame work includes input, composition, layout and preparing the draw. It cannot attribute an exact duration to Compose composition alone. Deadline misses describe app frames. Android’s app frame statistics on this device did not provide consistently usable display-present timestamps for counting exact compositor drops. [Android frame timing fields](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/libs/hwui/FrameInfo.h)

## Findings and corrections

- Playlists starts with the stored playlist summaries and creates its list and title immediately. Its cover-track query and artwork still load separately.
- Songs prepares its sort order and letter sections off the main thread. Albums and Artists prepare groups before entry when possible, then order the groups on entry. Favorites and History also run the ordering path, including for the default recent order. Before this change, those pages omitted the entire lazy list until an ordering result arrived. That delayed their title and introduced the cost of composing and laying out visible rows on a later animation frame. Artists also builds portrait rows, which can fetch artwork independently.
- The Library detail lists now show their header during initial ordering when the list is at the top. A temporary non-scrollable list state protects the real scroll position until rows arrive. Initially scrolled destinations still wait for their rows before laying out the restored position.
- The bottom chrome spring previously published a new composition-local padding value on each animation frame. Library detail lists now read that clearance in lazy-list measurement. The footer follows the same spring and the list retains the same insets.

## Visual navigation timings

Each cell shows **visible / settled** in milliseconds from touch release, before → after.

| Route | First forward | Warm forward | First Back | Warm Back |
| --- | ---: | ---: | ---: | ---: |
| Playlists | 416 / 605 → 343 / 612 | 341 / 523 → 329 / 512 | 513 / 767 → 484 / 705 | 432 / 602 → 461 / 682 |
| Favorites | 396 / 470 → 415 / 488 | 267 / 403 → 290 / 477 | 504 / 693 → 497 / 698 | 441 / 660 → 420 / 639 |
| Songs | 516 / 516 → 505 / 505 | 337 / 371 → 361 / 459 | 556 / 708 → 521 / 705 | 454 / 696 → 432 / 637 |
| Albums | 528 / 528 → 517 / 517 | 340 / 423 → 353 / 385 | 585 / 737 → 550 / 793 | 457 / 734 → 465 / 684 |
| Artists | 526 / 526 → 591 / 591 | 349 / 399 → 372 / 406 | 538 / 757 → 466 / 767 | 450 / 637 → 442 / 661 |
| History | 489 / 489 → 450 / 517 | 345 / 378 → 337 / 436 | 555 / 741 → 505 / 674 | 435 / 604 → 411 / 615 |

The median first visible forward frame across the 12 recorded actions changed from 372 ms to 366 ms. The median settle changed from 480 ms to 496 ms. For Back, the corresponding medians were 480 → 466 ms and 702 → 683 ms. The longest observed interval between recorded frames during visible page movement was 93 ms before and 101 ms after. Capture gaps can include encoder omissions.

## Unrecorded frame measurements

Peak main-thread work uses the largest app UI frame interval in the first 700 ms after each release. The warm value is the median peak across three visits.

| Route | Forward peak cold, ms | Forward peak warm, ms | Back peak cold, ms | Back peak warm, ms |
| --- | ---: | ---: | ---: | ---: |
| Playlists | 190 → 171 | 127 → 113 | 40 → 31 | 27 → 26 |
| Favorites | 171 → 129 | 108 → 87 | 34 → 30 | 25 → 27 |
| Songs | 271 → 214 | 179 → 145 | 43 → 35 | 151 → 28 |
| Albums | 249 → 239 | 170 → 161 | 220 → 39 | 29 → 30 |
| Artists | 309 → 295 | 191 → 183 | 39 → 45 | 32 → 34 |
| History | 265 → 215 | 176 → 147 | 38 → 36 | 28 → 30 |

Across the 24 forward actions per build, the median peak main-thread frame fell from 175 ms to 154 ms. Deadline misses were 154/229 (67%) before and 160/248 (65%) after. For the 24 Back actions they were 42/156 (27%) before and 34/159 (21%) after. The 60 Hz refresh period is 16.7 ms. Forward navigation still misses many frame deadlines on this debug build, especially during the first populated list draw. The long UI stage was larger than the issue-draw-to-frame-completion stage in the forward outliers. The results support a main-thread bottleneck and do not isolate text layout, row subcomposition, asset preparation or runtime scheduling individually.

## Verification

All 76 JVM tests passed. The baseline APK matched the original installed APK, and the replacement matched the same package ID and signing certificate. The replacement installed with `adb install -r`.

All six routes passed the Light-mode title and Back-control checks through Android’s accessibility tree. The Songs list returned to the same scrolled content, with an identical list screenshot crop before and after reopening. Rapid open and System Back worked, and Artists opened and closed with animator scale set to zero. The device was returned to Dark appearance and animator scale 1×.
