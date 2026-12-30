# Rexy screenshots

Connect an unlocked Android phone in portrait with USB debugging authorized. Use the
project JDK (tested with JDK 21), Python 3, ADB on PATH and Android SDK build tools
36.0.0. The SDK location comes from local.properties, ANDROID_HOME or ANDROID_SDK_ROOT.
Leave the phone at native resolution and avoid touching it during capture. Dismiss
notifications first. Full-display screenshots include system bars, the current clock,
battery indicators and any on-screen keyboard or notification overlays.

From the repository root, capture both appearances with one command.

```sh
python3 tools/screenshots.py
```

List the stable names, select one screen in both appearances, or select multiple
screens in just one appearance. Set ANDROID_SERIAL or pass --serial when multiple
devices are attached.

```sh
python3 tools/screenshots.py --list
python3 tools/screenshots.py 18-lyrics
python3 tools/screenshots.py --theme dark 01-home 17-now-playing 22-song-memories
```

Every invocation that captures images creates a new ignored
`captures/YYYYMMDD-HHMMSS/` folder with `light/` and/or `dark/` subdirectories.
The numbers stay the same for partial captures. A failure exits nonzero and reports
missing images. Inspect the output for overlays and rerun individual names as needed.

## Device and fixture isolation

The script builds the instrumented variant and its test APK, then uses the performance
tools' verifier to check both packaged IDs, the merged runner and target, and disabled
backup. It updates only `com.rex.rexy.instrumented` and `com.rex.rexy.instrumented.test`
for the selected Android user. **Each run clears the isolated target's data**, including
earlier test fixtures. The script never uninstalls an app. If installation fails,
resolve the isolated build or signing mismatch before retrying.

The runner launches a Compose test activity. Production screen composables receive
synthetic tracks, cover art, playlists, listening events, lyrics and moments.
Player and menu actions use Compose semantics. The timer uses an idle ExoPlayer.
Memory lookups use a read-only test provider. No shared songs, device theme changes,
real playback, computer pairing or destructive confirmations are needed.
Rexy Connect shows its unpaired state. The workflow exercises screen presentation
and selected interactions, not full end-to-end navigation.

After Compose settles, the test compares downsampled display frames and saves the
original full-resolution frame as PNG. The script retrieves the files with ADB
from the isolated app's external files directory and checks PNG signatures, endings
and dimensions. The device copies remain until the next isolated reset. Changes in
system UI, dates and cache sizes are normal. Review the PNGs before sharing.

## Extending coverage

Append a unique numbered name to `app/src/androidTest/assets/screens.txt`.
In `app/src/androidTest/java/com/rex/rexy/ScreenshotTest.kt`, map it to the
production composable and add any interaction and readiness checks. Keep data
in CaptureFixtures.kt and the simulated media lookup in CaptureMediaContext.kt.
The screenshot test skips normal instrumentation runs without the screens argument.
