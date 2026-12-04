<p align="center">
  <img alt="Tempo" title="Tempo" src="mockup/svg/horizontal_logo.svg" width="250">
</p>

<p align="center">
  <b>A fast Navidrome client for Android that keeps your library on the phone</b>
</p>

<p align="center">
  <a href="https://github.com/X-4-dev/Tempo/actions/workflows/test.yml"><img alt="tests" src="https://github.com/X-4-dev/Tempo/actions/workflows/test.yml/badge.svg"></a>
  <a href="LICENSE"><img alt="license: GPL-3.0" src="https://img.shields.io/badge/license-GPL--3.0-blue.svg"></a>
</p>

**Tempo** is an open-source music client for [Navidrome](https://www.navidrome.org/), built natively for Android. It keeps a copy of your library's details on the phone, so even a very large library opens, browses and searches at once instead of waiting on the server. Music still streams from your server, or plays from your downloads when you're offline.

This is a fork of [Tempo by Antonio Cappiello](https://github.com/CappielloAntonio/tempo), with fixes and features from the [Tempus](https://github.com/eddyizm/tempus) fork, rebuilt around Navidrome. Version 1.0.0 is its first release.

<p align="center">
  <img src="mockup/screenshots/home.png" width="200">
  <img src="mockup/screenshots/album.png" width="200">
  <img src="mockup/screenshots/player.png" width="200">
</p>

## What this fork adds

- **A local library.** The server's catalogue is synced to a database on the phone, so browsing and search don't wait for the network.
- **Separate play queues**, each with its own position, shuffle and repeat.
- **A smart playlist builder** that runs its rules on the phone.
- **A test suite.** Upstream has no tests; this fork has over 300 test classes, including tests that start whole screens. See [testing](docs/testing.md).

## How this fork was built

The code this fork adds was written by [Claude Code](https://claude.com/claude-code), Anthropic's coding agent. X-4-dev directed the work and decided what to build. Commits by the original Tempo and Tempus authors keep their names.

## Requirements

- **Android 11** or later.
- A **Navidrome** server. Tempo signs in to Navidrome's own API as well as its Subsonic API, and refuses other Subsonic servers at login.
- No Google Play services: Tempo has no Chromecast or Android Auto support.

The app id is `com.xminus4.tempo`. It installs next to upstream Tempo, and next to this fork's test builds (`com.x_4.tempo.degoogled`), rather than replacing them; nothing carries over from those, so sign in again and let the library sync.

## Features

### Your library on the phone
- Albums, artists, songs, genres and playlists are synced to the phone in the background, on Wi-Fi and while charging by default. The first **full sync** takes a while on a big library; after that a **quick sync** picks up only what changed.
- Every catalogue, page and list reads that copy, so nothing waits on the server. Streams, covers, stars, ratings, play counts and playlists still come from it.
- **Library statistics** count the artists, albums and songs, and show how much room the copy takes.
- A **home network address** (optional) lets Tempo use your server's local address on your Wi-Fi and the public one elsewhere.

### Search
- One search box for songs, albums and artists, answered from the local copy.
- **Filters** for genre, years, release type, starred, rated 4+, never played and downloaded, with a choice of sort.
- Any search can be saved as a **smart playlist**.

### Play queues
- Each album, playlist, mix or search you start gets **its own queue**, which keeps its song, position, shuffle and repeat. Earlier queues stay, so you can switch back from the chips on the player's queue page.
- **Pin** the queues you want to keep; older ones are dropped once you reach the number you chose.
- **Save any queue as a playlist** on the server: as a new playlist, added to one, or replacing one, optionally from the current song on.

### Smart playlists
- Build rules from title, artist, album, genre (any of, none of), mood, year and original year, album type, date added, rating, stars, play count, last played, length and BPM, and Tempo makes a queue from your library.
- **Regenerate** when you ask, each time Tempo starts, once a day or once a week, and save the list as an ordinary playlist when you like it.
- The rules stay on your phone, so they work on stock Navidrome however large the library. Smart playlists made on the server are shown too, to play and view.

### Mixes
- **Mix** (formerly artist radio) starts a mix from a song, album, artist or genre.
- **Made for you** and **Artist mixes** on Home offer mixes from the songs and artists you starred.
- **Keep playing after the queue** adds a mix when a queue runs out.

### Home
- Discovery, Made for you, Artist mixes, Best of, your top songs, starred songs, albums and artists, new releases, flashbacks, most played, last played, recently added and pinned playlists. Shared links are on Library.
- **Reorganize Home** and **Reorganize Library** to choose and order the sections; hidden sections load nothing.

### Player
- Seek buttons (back and forward 10 seconds) beside play, gapless playback, playback speed with optional pitch, and a sleep timer.
- **Lyrics**, synced when the server has them, saved with downloads for offline listening.
- The player takes its colours from the cover.

### Downloads and offline
- Download songs, albums, playlists, or everything you starred, with their lyrics.
- Optional conversion to a smaller format, done by Navidrome, and a choice of storage.
- Select several downloads at once to play next, add to a playlist or remove.

### Ratings, stars and sharing
- Rate songs, star songs, albums and artists, and see both on every list.
- Skip low-rated songs in mixes and shuffle.
- **Share links**: share a song, album or playlist; anyone using Tempo with the same server can open the link and play it, whatever their account.

### Everything else
- Settings on eight topic pages: Server & account, Library, Appearance, Playback, Streaming & data, Downloads, Storage & cache, and About.
- Plays are recorded on Navidrome, which can pass them on to Last.fm.
- Light and dark themes, in English and Greek.

### Not in this fork
Podcasts, internet radio stations, Chromecast, Android Auto, ReplayGain and support for servers other than Navidrome were removed, so the rest could be simpler and faster.

## Screenshots

<p align="center">
  <img src="mockup/screenshots/artist.png" width="200">
  <img src="mockup/screenshots/queues.png" width="200">
  <img src="mockup/screenshots/search.png" width="200">
  <img src="mockup/screenshots/smart_playlist.png" width="200">
</p>

<p align="center">
  <b>Dark theme</b>
</p>

<p align="center">
  <img src="mockup/screenshots/home_dark.png" width="200">
  <img src="mockup/screenshots/player_dark.png" width="200">
</p>

## Building

Tempo builds with the Gradle wrapper and JDK 17:

```
./gradlew assembleDegoogledRelease        # the release APK (unsigned)
./gradlew testDegoogledDebugUnitTest      # the unit and screen tests
```

[Testing](docs/testing.md) describes the tests, the screenshot checks and the baseline profile.

## Credits

Tempo was created and is maintained upstream by Antonio Cappiello: [CappielloAntonio/tempo](https://github.com/CappielloAntonio/tempo). If you would like to support the original project, you can do so on its [**sponsorship page**](https://www.buymeacoffee.com/a.cappiello). Many fixes and features in this fork come from [Tempus](https://github.com/eddyizm/tempus) and its contributors; their commits keep their authors.

## License

Tempo is released under the [GNU General Public License v3.0](LICENSE).
