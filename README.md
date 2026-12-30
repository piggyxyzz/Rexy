<p align="center">
  <img src="docs/assets/logo.png" width="100" alt="Rexy">
</p>

<h1 align="center">Rexy</h1>

<p align="center">
  Rexy started with a simple idea: listening to your own music should feel special.
</p>

<p align="center">
  An offline-first music player for Android.
</p>

<p align="center">
  <a href="#features">Features</a> ·
  <a href="#installation">Installation</a> ·
  <a href="#license">License</a>
</p>

<p align="center">
  <img src="docs/assets/screenshots/01-home.png" width="30%" alt="Home">
  <img src="docs/assets/screenshots/17-now-playing.png" width="30%" alt="Now Playing">
  <img src="docs/assets/screenshots/18-lyrics.png" width="30%" alt="Lyrics">
</p>

## About

Rexy is a free, open-source music player for local audio
files on Android, built with Kotlin and Jetpack Compose.

It started as a personal project to build a music player
I would enjoy using every day.

## Features

- Local music playback powered by Media3
- Light and dark themes
- Synchronized lyrics with editing and timing adjustment
- Playlists, favorites and listening history
- Personalized mixes and listening statistics
- Music metadata editing
- Memory Drop and Memory Radio
- USB playback controls through Rexy Connect
- Backup and restore

## Music & Memories

Some songs remind us of a particular place, person or time
in our lives. Rexy lets you preserve those associations.

- **Memory Drop:** Save a moment in a song with an optional note.
- **Memory Radio:** Revisit your saved moments in a dedicated listening session.
- **Déjà Vu:** Rediscover memories from earlier times.

<p align="center">
  <img src="docs/assets/screenshots/15-discover.png" width="30%" alt="Discover">
</p>

## Rexy Connect

Control music playing on your Android phone from your Linux
desktop over USB.

Rexy Connect integrates with Linux media controls through
MPRIS. It does not require Wi-Fi, Bluetooth or USB debugging.
A separate desktop companion is required.

Pair only when the codes match on both screens. A trusted computer can
control playback and request the current track, artwork and Memory Radio
clip details over USB. The phone keeps its private key in Android Keystore
and the computer's certificate fingerprint outside Android backup.
Revoke access in **Now Playing → Rexy Connect → Trusted computer**.

## Local data and backups

Android and trusted media controllers can see your playback queue and
control playback. Memory notes are kept out of media controls and Connect.

Rexy allows Android cloud backup and device transfer only for appearance,
online lookup, screen awake, repeat and shuffle preferences. To move your
music library, copy your audio separately. Manual backups made through
**Settings → Backup & Restore** can include listening history, searches,
saved lyrics and memory notes. They are unencrypted. Choose a private
location, including when using a cloud storage provider.

## Optional online lookups

Local playback works offline. All three online lookups are enabled by
default. Choose **Not now** on the welcome screen to turn them off in
**Settings** before granting music access. Each service receives the
lookup terms below and connection information such as your IP address.
Lookup requests do not include audio files or memory notes.

| Setting | Service | What Rexy sends |
| --- | --- | --- |
| Lyrics → Automatically fetch lyrics | LRCLIB | Track title and artist, plus album and duration when available. |
| Library & Data → Automatically enrich music library | MusicBrainz | Track title, duration range, and artist or album when available. |
| Library & Data → Download artist profiles | Wikidata and Wikimedia Commons | Artist and album names or a MusicBrainz artist ID to find a portrait, then the image filename for the portrait and credits. |

Turning off a lookup keeps its cached results. You can still request
lyrics or metadata manually. **Find metadata** uses the title and artist
in the editor, including unsaved changes, and a duration range.
The repository sets `rexyMusicBrainzContact` in `gradle.properties`.
Rexy includes this contact in the MusicBrainz User-Agent. Builds with an
empty or invalid contact pause MusicBrainz lookups.

## Installation

Rexy requires Android 8.0 (API 26) or newer.

The first public release is currently in preparation.

## Building from source

### Requirements

- Git
- JDK 25 for the [Gradle daemon](gradle/gradle-daemon-jvm.properties)
- Android SDK Platform 37 (compile and target API 37) and Build Tools 36.0.0
- Android NDK 29.0.14206865 (r29) and CMake 4.1.2 for the bundled TagLib library

Install the Android packages with Android Studio's SDK Manager or
`sdkmanager`. Set `ANDROID_HOME` to the SDK directory or configure
`sdk.dir` in `local.properties`. Use the included Gradle wrapper.

### Build

```sh
git clone https://github.com/piggyxyzz/Rexy.git
cd Rexy
./gradlew :app:assembleDebug
```

The debug APK is generated in `app/build/outputs/apk/debug/`.

The [TagLib build guide](docs/taglib-build.md) covers the pinned native
sources, build verification and corresponding source for releases.

## Contributing

Bug reports, suggestions and contributions are welcome through
[GitHub Issues](https://github.com/piggyxyzz/Rexy/issues).

## License

Rexy is licensed under the [GNU General Public License, version 3 only](LICENSE)
(`GPL-3.0-only`).

The [third-party inventory](docs/third-party.md) lists release dependencies,
native components, licensing evidence and open distribution questions.
See the [bundled notices](app/src/main/assets/licenses/) for license texts
and [asset provenance](docs/asset-provenance.md) for artwork, fonts,
screenshots and test fixtures.
