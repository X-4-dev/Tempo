<p align="center">
  <img alt="Tempo" title="Tempo" src="mockup/svg/horizontal_logo.svg" width="250">
</p>

<p align="center">
  <b>Access your music library on all your android devices</b>
</p>

<p align="center">
  Tempo is a client for Navidrome servers.
</p>

**Tempo** is an open-source music client for [Navidrome](https://www.navidrome.org/), built natively for Android. This is a fork of [Tempo by Antonio Cappiello](https://github.com/CappielloAntonio/tempo) that works with **Navidrome only** and keeps a **copy of your library's metadata on the phone**, so even a very large library (over a million songs) opens and browses at once instead of waiting on the server. It also carries fixes and features from the [Tempus](https://github.com/eddyizm/tempus) fork.

Tempo does not rely on magic algorithms to decide what you should listen to. Instead, the interface is built around your listening history, randomness, and optionally integrates with services like Last.fm to personalize your music experience.

**One build:** the app has no Google Play services dependency, so there is **no Chromecast or Android Auto support**. Its app id is `com.x_4.tempo.degoogled`; it installs next to upstream Tempo rather than replacing it. Tempo needs **Android 11 or later**.

## Features
- **Navidrome only**: Tempo signs in to Navidrome's own API as well as its Subsonic API, and refuses other Subsonic servers at login.
- **Local library**: albums, artists, songs and genres are synced to the phone (a Full Scan the first time, then a Quick Scan for what changed), and every catalogue, page, list and search reads that copy. Syncs run in the background, on Wi-Fi and charging by default. Streams, covers, stars, ratings, play counts and playlists still come from the server.
- **Sleek and Intuitive UI**: a clean interface tailored to your preferences and listening history.
- **Browse and Search**: artists, albums, genres, playlists, decades, folders and more, from the local copy.
- **Streaming and Offline Mode**: stream from your server, or download tracks (with their lyrics) to play offline.
- **Playlist Management**: create, edit and manage playlists.
- **Gapless Playback**: uninterrupted playback between tracks.
- **Scrobbling Integration**: Last.fm scrobbling and recommendations through Navidrome.
- **Radio**: internet radio stations configured on the server.
- **Transcoding Support**: choose a transcoding profile for streaming and downloads; Navidrome does the transcoding.
- **Music libraries**: switch between the server's music libraries from the toolbar.

<p align="center">
    <img src="mockup/feat/1_screenshot.png" width=200>
    <img src="mockup/feat/2_screenshot.png" width=200>
    <img src="mockup/feat/3_screenshot.png" width=200>
    <img src="mockup/feat/4_screenshot.png" width=200>
    <img src="mockup/feat/5_screenshot.png" width=200>
    <img src="mockup/feat/6_screenshot.png" width=200>
    <img src="mockup/feat/7_screenshot.png" width=200>
    <img src="mockup/feat/8_screenshot.png" width=200>
</p>

## Credits
Tempo was created and is maintained upstream by Antonio Cappiello: [CappielloAntonio/tempo](https://github.com/CappielloAntonio/tempo). If you would like to support the original project, you can do so on its [**sponsorship page**](https://www.buymeacoffee.com/a.cappiello). Many fixes and features in this fork come from [Tempus](https://github.com/eddyizm/tempus) and its contributors; their commits keep their authors.

The screenshots below are upstream's and may differ from this build.

## Screenshot

<p align="center">
  <b>Light theme</b>
</p>

<p align="center">
    <img src="mockup/light/1_screenshot.png" width=200>
    <img src="mockup/light/2_screenshot.png" width=200>
    <img src="mockup/light/3_screenshot.png" width=200>
    <img src="mockup/light/4_screenshot.png" width=200>
    <img src="mockup/light/5_screenshot.png" width=200>
    <img src="mockup/light/6_screenshot.png" width=200>
    <img src="mockup/light/7_screenshot.png" width=200>
    <img src="mockup/light/8_screenshot.png" width=200>
</p>

<br>

<p align="center">
  <b>Dark theme</b>
</p>

<p align="center">
    <img src="mockup/dark/1_screenshot.png" width=200>
    <img src="mockup/dark/2_screenshot.png" width=200>
    <img src="mockup/dark/3_screenshot.png" width=200>
    <img src="mockup/dark/4_screenshot.png" width=200>
    <img src="mockup/dark/5_screenshot.png" width=200>
    <img src="mockup/dark/6_screenshot.png" width=200>
    <img src="mockup/dark/7_screenshot.png" width=200>
    <img src="mockup/dark/8_screenshot.png" width=200>
</p>

## License

Tempo is released under the [GNU General Public License v3.0](LICENSE). Feel free to modify, distribute, and use the app in accordance with the terms of the license. Contributions to the project are also welcome. 
