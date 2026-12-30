<p align="center">
  <img src="docs/assets/logo.png" width="100" alt="Rexy">
</p>

<h1 align="center">Rexy</h1>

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

## Installation

**Requirements:** Android 8.0 or newer.

The first public release is currently in preparation.

## Building from source

### Requirements

- Android Studio
- Android SDK 37
- JDK 25 (development environment)
- Git

### Build

```sh
git clone https://github.com/piggyxyzz/Rexy.git
cd Rexy
./gradlew :app:assembleDebug
```

The debug APK is generated in `app/build/outputs/apk/debug/`.

For details about the bundled TagLib dependency, see
[TagLib build documentation](docs/taglib-build.md).

## Contributing

Bug reports, suggestions and contributions are welcome through
[GitHub Issues](https://github.com/piggyxyzz/Rexy/issues).

## License

Rexy is licensed under the
[GNU General Public License v3.0](LICENSE).
