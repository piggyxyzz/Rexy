# Rexy asset provenance

## AI-assisted Rexy artwork

The project owner confirms that the Rexy branding, launcher artwork, and custom icons were created using ChatGPT under their direction. This record covers the marks and signatures in `app/src/main/assets/branding/`, the Light and Dark launcher images in `app/src/main/res/mipmap-*/ic_rexy_*.png`, and the custom `rexy_*.xml` artwork in `app/src/main/res/drawable/`. The adaptive launcher icon definitions in `app/src/main/res/mipmap-anydpi-v26/` reference that artwork.

## Bundled third-party assets

| Asset | Attribution and terms | Where the notice is kept |
| --- | --- | --- |
| Material Design icons Home, Explore, Library Music, and Search | [Google Material Design Icons](https://github.com/google/material-design-icons), Apache License 2.0. The vectors carry Android Open Source Project copyright notices. | The headers of `baseline_home_24.xml`, `baseline_explore_24.xml`, `baseline_library_music_24.xml`, and `baseline_search_24.xml` in `app/src/main/res/drawable/`. The [Apache license text](../app/src/main/assets/licenses/apache-2.0.txt) ships with the app. |
| Inter Regular, Medium, SemiBold, and Bold | [The Inter Project Authors](https://github.com/rsms/inter/blob/master/LICENSE.txt), SIL Open Font License 1.1. | The four TTFs in `app/src/main/res/font/` and the bundled [Inter copyright and OFL notice](../app/src/main/assets/licenses/inter-ofl-1.1.txt). |

Wikimedia Commons portraits are fetched at runtime. Rexy keeps the individual creator, source, and license information with each eligible portrait. Their terms follow the individual files.

## Instrumentation covers

The earlier fixture commits (`e0f7162` and `91f64cc`) and the embedded image metadata did not identify a source or author for either cover. The fixtures now use original geometric test art drawn by [`tools/replace_test_covers.py`](../tools/replace_test_covers.py) from solid colors and simple shapes. The script takes the existing fixtures as inputs and uses Pillow and Mutagen. It requires no artwork downloads.

- `artwork/with-cover.mp3` embeds a 640 × 320 PNG, which preserves the wide-image decode and thumbnail tests. `artwork/without-cover.mp3` remains the cover-free control.
- `tag-editor/fixture.mp3`, `fixture.flac`, and `fixture.m4a` each embed a 32 × 32 JPEG, preserving the cover-retention tests across ID3, FLAC pictures, and MP4 cover art.

The replacements preserve the encoded audio streams and all non-cover tags. The fixtures remain under `app/src/androidTest/assets/`. The earlier Git commits still contain the superseded covers. A source archive of the updated tree contains the new fixtures, while a full history export also contains those earlier copies.
