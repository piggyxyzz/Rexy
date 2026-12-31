# Rexy asset provenance

## AI-assisted Rexy artwork

The project owner confirms that the Rexy branding, launcher artwork, and custom icons were created using ChatGPT under their direction. This record covers the marks and signatures in `app/src/main/assets/branding/`, the Light and Dark launcher images in `app/src/main/res/mipmap-*/ic_rexy_*.png`, and the custom `rexy_*.xml` artwork in `app/src/main/res/drawable/`. The adaptive launcher icon definitions in `app/src/main/res/mipmap-anydpi-v26/` reference that artwork.

## README images

The [logo](assets/logo.png) is a byte-for-byte copy of the [192 × 192 Dark launcher icon](../app/src/main/res/mipmap-xxxhdpi/ic_rexy_dark.png).

### Showcase album covers

The developer confirms that these three covers were created specifically for Rexy using ChatGPT image generation under the developer’s creative direction. Commit `bff1a5a` added the PNGs to [the showcase test assets](../app/src/androidTest/assets/showcase/artwork/).

| Fictional album | Cover image |
| --- | --- |
| After Rain | [`after-rain.png`](../app/src/androidTest/assets/showcase/artwork/after-rain.png) |
| Glass Cities | [`glass-cities.png`](../app/src/androidTest/assets/showcase/artwork/glass-cities.png) |
| Tidal Drift | [`tidal-drift.png`](../app/src/androidTest/assets/showcase/artwork/tidal-drift.png) |

[CaptureFixtures.kt](../app/src/androidTest/java/com/rex/rexy/CaptureFixtures.kt) supplies the fictional showcase library’s tracks, artists, lyrics, playlists, listening events and memories. It loads these PNGs and draws the other five album covers with gradients and shapes. [ScreenshotTest.kt](../app/src/androidTest/java/com/rex/rexy/ScreenshotTest.kt) renders the library in the isolated instrumentation app. The release APK excludes these test assets.

The [README preview](../README.md#preview) shows all three covers together in [Albums](assets/screenshots/showcase/07-albums.png). [Now Playing](assets/screenshots/showcase/17-now-playing.png) also shows the After Rain cover for the fictional track “Night Train”.

### Earlier screenshots

Commit `c23118a` added the logo and the original [Home](assets/screenshots/01-home.png), [Discover](assets/screenshots/15-discover.png), [Now Playing](assets/screenshots/17-now-playing.png) and [Lyrics](assets/screenshots/18-lyrics.png) screenshots. They show a synthetic library. The PNGs match the local Dark captures byte-for-byte. Git ignores the original capture directory. The system bars come from the capture device.

The [capture workflow](screenshots.md) was committed later in `3732170` and `082856f`. Git does not record the exact revision used for the original captures.

## Historical branding

| Commits | What Git records |
| --- | --- |
| `e2cc9bf` to `7a4f5ac` | The baseline included `drawable/ic_launcher_background.xml`, `drawable/ic_launcher_foreground.xml` and the `ic_launcher` and `ic_launcher_round` XML and WebP resources under `app/src/main/res/mipmap-*/`. Commit `7a4f5ac` removed them. Their original author, source and license are unverified. |
| `c5f4e80` and `7a4f5ac` | The first commit added the Rexy SVG marks and signatures, launcher PNGs and vector resources. The second revised the SVGs, Light and Dark PNGs and `rexy_mark_*.xml` vectors. The owner statement above covers the current branding. The repository does not separately document the creation of each superseded version. |

The earlier files remain accessible in Git history.

## Bundled third-party assets

| Asset | Attribution and terms | Where the notice is kept |
| --- | --- | --- |
| Material Design icons Home, Explore, Library Music, and Search | [Google Material Design Icons](https://github.com/google/material-design-icons), Apache License 2.0. The vectors carry Android Open Source Project copyright notices. | The headers of `baseline_home_24.xml`, `baseline_explore_24.xml`, `baseline_library_music_24.xml`, and `baseline_search_24.xml` in `app/src/main/res/drawable/`. The [Apache license text](../app/src/main/assets/licenses/apache-2.0.txt) ships with the app. |
| Inter Regular, Medium, SemiBold, and Bold | [The Inter Project Authors](https://github.com/rsms/inter/blob/master/LICENSE.txt), SIL Open Font License 1.1. | The four TTFs in `app/src/main/res/font/` and the bundled [Inter copyright and OFL notice](../app/src/main/assets/licenses/inter-ofl-1.1.txt). |

Wikimedia Commons portraits are fetched at runtime. Rexy keeps the individual creator, source, and license information with each eligible portrait. Their terms follow the individual files.

## Instrumentation audio

These five files live under [app/src/androidTest/assets/](../app/src/androidTest/assets/).

| First commit | Files | Verified audio content |
| --- | --- | --- |
| `e0f7162` | `artwork/with-cover.mp3`, `artwork/without-cover.mp3` | Each decodes to 0.4 seconds of silence. |
| `91f64cc` | `tag-editor/fixture.mp3`, `tag-editor/fixture.flac`, `tag-editor/fixture.m4a` | Each contains approximately six seconds of a 440 Hz tone. |

The encoded audio streams match those in the original commits. The files carry FFmpeg encoder metadata. The original creator, generation commands and any separate audio license are unknown.

## Instrumentation covers

Commit `1d9541d` replaced the embedded covers with geometric test art drawn by [`tools/replace_test_covers.py`](../tools/replace_test_covers.py). The script uses Pillow and Mutagen with the existing audio files and requires no artwork downloads. Its output matches the current embedded images byte-for-byte.

- `artwork/with-cover.mp3` embeds a 640 × 320 PNG, which preserves the wide-image decode and thumbnail tests. `artwork/without-cover.mp3` remains the cover-free control.
- `tag-editor/fixture.mp3`, `fixture.flac`, and `fixture.m4a` each embed a 32 × 32 JPEG, preserving the cover-retention tests across ID3, FLAC pictures, and MP4 cover art.

The replacements preserved the non-cover tags. The earlier commits retain a two-color PNG in `e0f7162` and a single-color JPEG shared by the three tag-editor files in `91f64cc`. Neither the commits nor the image metadata identify the original authors, sources or licensing terms. A source archive of the current tree contains only the replacement covers.
