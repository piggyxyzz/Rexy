# Rexy asset provenance

## AI-assisted Rexy artwork

The project owner confirms that the Rexy branding, launcher artwork, and custom icons were created using ChatGPT under their direction. This record covers the marks and signatures in `app/src/main/assets/branding/`, the Light and Dark launcher images in `app/src/main/res/mipmap-*/ic_rexy_*.png`, and the custom `rexy_*.xml` artwork in `app/src/main/res/drawable/`. The adaptive launcher icon definitions in `app/src/main/res/mipmap-anydpi-v26/` reference that artwork.

## README images

The [logo](assets/logo.png) is a byte-for-byte copy of the [192 × 192 Dark launcher icon](../app/src/main/res/mipmap-xxxhdpi/ic_rexy_dark.png).

### Showcase album covers

The developer confirms that these three covers were created specifically for Rexy using ChatGPT image generation under the developer’s creative direction. Commit `e17929f` added the PNGs to [the showcase test assets](../app/src/androidTest/assets/showcase/artwork/).

| Fictional album | Cover image |
| --- | --- |
| After Rain | [`after-rain.png`](../app/src/androidTest/assets/showcase/artwork/after-rain.png) |
| Glass Cities | [`glass-cities.png`](../app/src/androidTest/assets/showcase/artwork/glass-cities.png) |
| Tidal Drift | [`tidal-drift.png`](../app/src/androidTest/assets/showcase/artwork/tidal-drift.png) |

[CaptureFixtures.kt](../app/src/androidTest/java/com/rex/rexy/CaptureFixtures.kt) supplies the fictional showcase library’s tracks, artists, lyrics, playlists, listening events and memories. It loads these PNGs and draws the other five album covers with gradients and shapes. [ScreenshotTest.kt](../app/src/androidTest/java/com/rex/rexy/ScreenshotTest.kt) renders the library in the isolated instrumentation app. The release APK excludes these test assets.

The [README preview](../README.md#preview) shows all three covers together in [Albums](assets/screenshots/showcase/07-albums.png). [Now Playing](assets/screenshots/showcase/17-now-playing.png) also shows the After Rain cover for the fictional track “Night Train”.

### Earlier screenshots

Commit `5761caa` added the logo and the original [Home](assets/screenshots/01-home.png), [Discover](assets/screenshots/15-discover.png), [Now Playing](assets/screenshots/17-now-playing.png) and [Lyrics](assets/screenshots/18-lyrics.png) screenshots. They show a synthetic library. The PNGs match the local Dark captures byte-for-byte. Git ignores the original capture directory. The system bars come from the capture device.

The [capture workflow](screenshots.md) was committed later in `deb579a` and `eff23bd`. Git does not record the exact revision used for the original captures.

## Historical branding

### Earlier Rexy artwork

The project owner confirms that the superseded artwork was created specifically for Rexy using ChatGPT image generation under the owner's creative direction. Commit `89f5917` introduced four SVG marks and signatures, two `rexy_mark_*.xml` vectors and ten Light and Dark launcher PNGs. Commit `bd8dc4d` retained those 16 files. Commit `84bf91b` replaced them.

### Android Studio launcher artwork

The 14 launcher resources introduced in `861e6ba` match [Google's Android Studio template](https://android.googlesource.com/platform/tools/adt/idea/+/df2f0a488b17df9e9278773a0aba1a08c209e159/android-templates/testData/golden/testNewComposeWearActivityApi35/Template%20test%20module/src/main/res/) byte for byte. They include `ic_launcher_background.xml`, `ic_launcher_foreground.xml`, two adaptive launcher XML files and ten `ic_launcher` and `ic_launcher_round` WebP images. Commit `84bf91b` removed the template resources.

The Android robot is reproduced or modified from work created and shared by Google and used according to terms described in the [Creative Commons 3.0 Attribution License](https://creativecommons.org/licenses/by/3.0/).

Every revision containing these launcher resources includes this credit in `NOTICE-ANDROID.md` at the repository root. Keep the credit and license link with copies of the artwork. See [Google's Android brand guidelines](https://developer.android.com/distribute/marketing-tools/brand-guidelines).

## Bundled third-party assets

| Asset | Attribution and terms | Where the notice is kept |
| --- | --- | --- |
| Material Design icons Home, Explore, Library Music, and Search | [Google Material Design Icons](https://github.com/google/material-design-icons), Apache License 2.0. The vectors carry Android Open Source Project copyright notices. | The headers of `baseline_home_24.xml`, `baseline_explore_24.xml`, `baseline_library_music_24.xml`, and `baseline_search_24.xml` in `app/src/main/res/drawable/`. The [Apache license text](../app/src/main/assets/licenses/apache-2.0.txt) ships with the app. |
| Inter Regular, Medium, SemiBold, and Bold | [The Inter Project Authors](https://github.com/rsms/inter/blob/master/LICENSE.txt), SIL Open Font License 1.1. | The four TTFs in `app/src/main/res/font/` and the bundled [Inter copyright and OFL notice](../app/src/main/assets/licenses/inter-ofl-1.1.txt). |

Wikimedia Commons portraits are fetched at runtime. Rexy keeps the individual creator, source, and license information with each eligible portrait. Their terms follow the individual files.

### Earlier source archives

The Material icons first appeared in `c8f0178` and Inter in `ce69c1d`. Commit `5018d48` added the standalone license files linked above. When sharing an earlier snapshot, include the [Apache 2.0 text](../app/src/main/assets/licenses/apache-2.0.txt) with the icons and the [Inter copyright and OFL text](../app/src/main/assets/licenses/inter-ofl-1.1.txt) with the fonts. Keep the icon headers and font metadata intact.

## Instrumentation audio

Codex generated these five synthetic fixtures during Rexy development using FFmpeg at 22,050 Hz in mono. They live under [app/src/androidTest/assets/](../app/src/androidTest/assets/).

| First commit | Files | Verified audio content |
| --- | --- | --- |
| `f77826a` | `artwork/with-cover.mp3`, `artwork/without-cover.mp3` | Each decodes to 0.4 seconds of silence. |
| `5018d48` | `tag-editor/fixture.mp3`, `tag-editor/fixture.flac`, `tag-editor/fixture.m4a` | Each contains approximately six seconds of a 440 Hz tone. |

The artwork tests use FFmpeg's `anullsrc` with the LAME MP3 encoder. The tag editor tests use FFmpeg's `sine` source with the LAME MP3, FLAC and AAC encoders. The original commands supplied synthetic tags. Mutagen normalized the MP3 lyrics into an ID3 `USLT` frame.

Replaying the recorded generation steps reproduced all five original files byte for byte, including tags and embedded images. The cover replacements below preserved the encoded audio streams.

## Instrumentation covers

Commit `7c6b1c1` replaced the embedded covers with geometric test art drawn by [`tools/replace_test_covers.py`](../tools/replace_test_covers.py). The script uses Pillow and Mutagen with the existing audio files and requires no artwork downloads. Its output matches the current embedded images byte-for-byte.

- `artwork/with-cover.mp3` embeds a 640 × 320 PNG, which preserves the wide-image decode and thumbnail tests. `artwork/without-cover.mp3` remains the cover-free control.
- `tag-editor/fixture.mp3`, `fixture.flac`, and `fixture.m4a` each embed a 32 × 32 JPEG, preserving the cover-retention tests across ID3, FLAC pictures, and MP4 cover art.

The original covers were also synthetic. At `f77826a`, Python generated a 640 × 320 PNG with equal vertical halves of `#AC4473` and `#3A52C0`. At `5018d48`, FFmpeg generated one solid blue 32 × 32 JPEG for all three tag editor files. Replaying the cover replacement script on the original fixtures reproduced all five current files byte for byte.
