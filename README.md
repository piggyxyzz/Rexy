<p align="center">
  <img src="docs/assets/logo.png" width="100" alt="Rexy">
</p>

<h1 align="center">Rexy</h1>

<p align="center">
  <em>Rexy started with a simple idea: listening to your own music should feel special.</em>
</p>

<p align="center">
  A free, open-source music player for Android. Play your local files offline,
  follow synced lyrics and save the moments you want to hear again.
</p>

<p align="center">
  <a href="#features">Features</a> ·
  <a href="#installation">Installation</a> ·
  <a href="#optional-online-lookups">Online lookups</a> ·
  <a href="#license">License</a>
</p>

<p align="center">
  <a href="https://github.com/piggyxyzz/Rexy/releases/latest"><img src="https://img.shields.io/badge/Download-Rexy-181818?style=for-the-badge&amp;logo=android&amp;logoColor=white" alt="Download Rexy"></a>
</p>

## Preview

<p align="center">
  <a href="docs/assets/screenshots/showcase/01-home.png?raw=true"><img src="docs/assets/screenshots/showcase/01-home.png" width="24%" alt="Home with a Morning mix and recently played songs"></a>
  <a href="docs/assets/screenshots/showcase/05-library.png?raw=true"><img src="docs/assets/screenshots/showcase/05-library.png" width="24%" alt="Library with playlists, favorites, songs, albums, artists and listening history"></a>
  <a href="docs/assets/screenshots/showcase/07-albums.png?raw=true"><img src="docs/assets/screenshots/showcase/07-albums.png" width="24%" alt="Albums sorted by name with cover art and song counts"></a>
  <a href="docs/assets/screenshots/showcase/15-discover.png?raw=true"><img src="docs/assets/screenshots/showcase/15-discover.png" width="24%" alt="Discover with saved moments and most-played tracks"></a>
</p>

<p align="center">
  <a href="docs/assets/screenshots/showcase/17-now-playing.png?raw=true"><img src="docs/assets/screenshots/showcase/17-now-playing.png" width="24%" alt="Now Playing with colors drawn from the album cover"></a>
  <a href="docs/assets/screenshots/showcase/18-lyrics.png?raw=true"><img src="docs/assets/screenshots/showcase/18-lyrics.png" width="24%" alt="Synced lyrics with the current line highlighted"></a>
  <a href="docs/assets/screenshots/showcase/24-memory-radio.png?raw=true"><img src="docs/assets/screenshots/showcase/24-memory-radio.png" width="24%" alt="Memory Radio replaying a saved part of Night Train"></a>
  <a href="docs/assets/screenshots/showcase/25-connect.png?raw=true"><img src="docs/assets/screenshots/showcase/25-connect.png" width="24%" alt="Rexy Connect ready to pair with a Linux computer over USB"></a>
</p>

## Features

### Music & playback
- Play your local music offline.
- Browse songs, albums, artists and playlists.
- Enjoy player colors that adapt to album artwork.
- Manage your queue, shuffle, repeat and sleep timer.

Use [Rexy Connect](#rexy-connect) to set repeat from your desktop.

### Lyrics
- Follow synchronized lyrics as your music plays.
- Import lyrics from files or paste your own.
- Edit lyrics and synchronize them line by line.
- Adjust timing for individual songs.
- Share your favorite lines as images.
- Find songs by searching saved lyrics.

### Memories
- **Memory Drop** — Save a moment in a song and attach a personal note.
- **Memory Radio** — Replay your saved moments as a continuous collection.
- **On This Day** — Revisit moments saved on the same day in previous years.
- **Right Now & After Hours** — Rediscover memories from similar times of day.

### Discover
- Enjoy personalized mixes that change throughout the day.
- Rediscover songs you haven't played lately.
- Explore your listening history and most-played tracks.

Home prepares four mixes each day and initially shows the one for the
current time of day.

### Library management
- Create and organize playlists.
- Edit song titles, artists, albums and release years.
- Back up and restore playlists, favorites, listening history, lyrics, memories and preferences. Music files are excluded.

### Personalization
- Choose between light and dark themes.
- Change the app's launcher icon.

Rexy plays local files offline. Three [optional online lookups](#optional-online-lookups)
are enabled by default for lyrics, metadata and artist portraits.

## Music & Memories

Sometimes it’s just a few seconds of a song that take you back.

To use **Memory Drop**, choose **Save moment** in the Now Playing menu
and add a note if you like. **Memory Radio** plays short clips around
your saved moments. In Discover, **On This Day** brings back moments
you saved on the same date in previous years.

## Rexy Connect

*Experimental · Linux*

Control music playing on your Android phone directly from your Linux desktop over USB.

- Play, pause, skip and seek through tracks.
- View current track information and album artwork.
- Integrate with native Linux media controls through MPRIS.
- Pair your devices over an encrypted connection.
- Revoke trusted computer access at any time.

Rexy Connect works without Wi-Fi, Bluetooth, internet access or USB debugging. Audio playback remains on your phone.

A separate Linux companion is required. The companion is still under development, with further improvements planned after Rexy 1.0.0.

Pair only when the codes match on both screens. A trusted computer can
control playback and request the current track, artwork and Memory Radio
clip details over USB. The phone keeps its private key in Android Keystore
and the computer's certificate fingerprint outside Android backup.
Revoke access in **Now Playing → Rexy Connect → Trusted computer**.

## Requirements

- Android 8.0 (Oreo) or newer.
- Music files stored on your device.
- Permission to access your local music library.

Internet access is only needed for optional online lookups, including lyrics, music metadata and artist portraits.

Rexy Connect additionally requires a compatible USB connection and the separate Linux companion.

## Installation

If no APK is available yet, you can [build Rexy from source](#building-from-source).

1. Download the latest APK from [GitHub Releases](https://github.com/piggyxyzz/Rexy/releases).
2. Open the downloaded APK and allow installation if prompted.
3. Launch Rexy and grant access to your music library.

To update Rexy, install the newer APK over your existing installation.

## Privacy & Data

Rexy plays your local music offline. Your playlists, listening history, lyrics, preferences and memories are stored on your device.

### Optional online lookups

Rexy uses third-party services to provide additional information about your music.

| Service | Purpose | Information sent |
|---|---|---|
| LRCLIB | Lyrics | Track title, artist, album and duration when available |
| MusicBrainz | Metadata | Track title, duration range and available artist or album |
| Wikidata and Wikimedia Commons | Artist portraits | Wikidata receives artist and album names or a MusicBrainz artist ID. Commons receives image filenames for portraits and credits. |

These lookups are enabled by default and can be disabled individually in Settings. Services also receive connection information such as your IP address. Audio files and personal memory notes are excluded from lookup requests.

To change these settings before granting music access, choose **Not now** on the welcome screen.

- **Settings → Lyrics → Automatically fetch lyrics**
- **Settings → Library & Data → Automatically enrich music library**
- **Settings → Library & Data → Download artist profiles**

Turning off a lookup keeps its cached results available offline. You can still request lyrics or metadata manually. **Find metadata** sends the title and artist from the editor, including unsaved changes, and a duration range.

The repository sets `rexyMusicBrainzContact` in [`gradle.properties`](gradle.properties). Rexy includes this project contact in the MusicBrainz User-Agent. Builds with a missing or invalid contact pause MusicBrainz lookups.

### Backup & restore

- Android cloud backup and device transfer are limited to appearance, online lookup, screen awake, repeat and shuffle preferences.
- Manual backups made through **Settings → Backup & Restore** can include playlists, favorites, listening history, saved lyrics, recent searches and memories with personal notes. They also include lyrics timing, metadata corrections and the **Automatically fetch lyrics** and **Keep screen awake** preferences.
- Manual backups are unencrypted. Store them somewhere private, including when using a cloud storage provider.
- Music files must be backed up separately.

### Media controls & Rexy Connect

Android and trusted media controllers can access playback information, including your queue, and control playback. Paired computers can receive track details, artwork and Memory Radio clip information over USB.

Personal memory notes remain private from these integrations.

To verify a pairing code or revoke computer access, see [Rexy Connect](#rexy-connect).

## Building from source

Rexy is built with Kotlin, Jetpack Compose and Media3.

### Prerequisites

- Git
- JDK 25 for the [Gradle daemon](gradle/gradle-daemon-jvm.properties)
- Android SDK Platform 37 (`platforms;android-37.0`)
- Android SDK Build Tools 36.0.0 (the default and minimum for Android Gradle plugin 9.5.0)
- Android NDK 29.0.14206865 (r29)
- CMake 4.1.2

The included wrapper uses Gradle 9.6.0. We recommend installing JDK 25
locally. If you already have a compatible Java runtime to start the
wrapper, Gradle can download JDK 25 for the daemon.

Install the required Android components using Android Studio's
SDK Manager or `sdkmanager`.

### Clone the repository

```bash
git clone https://github.com/piggyxyzz/Rexy.git
cd Rexy
```

### Build the APK

Set `ANDROID_HOME` to your Android SDK directory or configure
`sdk.dir` in `local.properties`.

Run the included Gradle wrapper:

```bash
./gradlew :app:assembleDebug
```

The debug APK will be generated at:

```text
app/build/outputs/apk/debug/app-debug.apk
```

### Native dependencies

Rexy bundles TagLib for audio metadata editing. See the
[TagLib build guide](docs/taglib-build.md) for native build
instructions, pinned dependencies and source distribution details.

## Contributing

Rexy is open source, and contributions are welcome.

Whether you're reporting a bug, suggesting an improvement,
or contributing code, your feedback helps make Rexy better.

- Report bugs and suggest features through [GitHub Issues](https://github.com/piggyxyzz/Rexy/issues).
- Discuss significant changes before starting implementation.
- Keep pull requests focused and test changes thoroughly.

Rexy values simplicity, responsiveness, privacy, and a smooth
listening experience. Contributions that preserve and improve
these qualities are especially welcome.

## Support

Rexy is free and always will be. If it makes listening to music a little more special, you can [buy me a plate of momo](https://buymemomo.com/rexymusic). A star, a bug report, or sharing Rexy with a friend means just as much.

## License

Copyright © 2026 Rex. Rexy is free software licensed under the
[GNU General Public License, version 3 only](LICENSE)
(`GPL-3.0-only`). To the extent permitted by applicable law, Rexy comes
without any warranty.

### Acknowledgements

Rexy is built with the help of several open-source projects.

- **Jetpack Compose** — User interface.
- **AndroidX Media3** — Audio playback and media controls.
- **Inter** — Typography, licensed under the SIL Open Font License 1.1.
- **TagLib** — Audio metadata reading and editing.
- **Kyant0's Android TagLib wrapper** — Android integration for TagLib.
- **utf8cpp** — UTF-8 processing, licensed under the Boost Software License 1.0.

Rexy also uses the following services for optional online features.

- [LRCLIB](https://lrclib.net/) — Lyrics.
- [MusicBrainz](https://musicbrainz.org/) — Music metadata.
- [Wikidata](https://www.wikidata.org/) and
  [Wikimedia Commons](https://commons.wikimedia.org/) —
  Artist matching, portraits and photo credits.

The showcase screenshots use a fictional music library with sample
track titles, artist names and lyrics. The screenshot code draws five
album covers and loads [three bundled images](app/src/androidTest/assets/showcase/artwork/)
for the others.

For additional licensing and attribution details, see the
[third-party inventory](docs/third-party.md),
[bundled notices](app/src/main/assets/licenses/),
[asset provenance](docs/asset-provenance.md) and
[TagLib build guide](docs/taglib-build.md). The inventory also tracks
open distribution questions for release dependencies and native components.

### Development

Rexy was developed with assistance from AI tools throughout
the development process, including programming, debugging,
testing, documentation and artwork creation. Product direction,
design decisions and final approval remain with the developer.

## Uninstalling

Long-press the Rexy icon on your home screen or app drawer
and select **Uninstall**, if available.

We recommend reconsidering your life choices before proceeding.
