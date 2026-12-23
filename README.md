# Museio

Museio is a music player for your own Jellyfin music library. Sign in to your server, and Museio streams your collection with a polished player, synced lyrics, Chromecast output, offline downloads, podcasts and a home-screen widget on Android, with matching apps for Google TV and LG webOS TVs.

> **100% vibe coded.** Every line of this app was written by AI, guided by prompts, with no hand-written code. It is a personal project, so expect rough edges and bugs, and do not rely on it for anything critical.

## Devices

| Device | App | Release file |
| --- | --- | --- |
| Android phones and tablets (Android 8.0 or newer) | Museio (`app.museio`) | `museio-<version>.apk` |
| Android Auto | Museio, through the phone app | Included in the phone app |
| Google TV and Android TV | Museio TV (`app.museio.tv`) | `museio-google-tv-<version>.apk` |
| LG webOS TVs | Museio for webOS | `museio-lg-webos-<version>.ipk` |

## What it does

### Your library

- Sign in to a Jellyfin server with a username and password, or with Quick Connect
- Browse albums, artists and playlists, and search the whole library
- Search inside playlists, albums and artist pages
- Shuffle everything, or start from any album or track
- Scrollbar on long lists

### Home (Listen Now)

- Museio header that shrinks as you scroll. Tap it to see the server name, version and connection status, and a Reconnect button when the connection is lost
- Trending charts, which can include several countries (add more in Settings with "Add another country")
- Recommendations and Discover mixes based on what you listen to
- Pull down to refresh: regenerates the Discover mixes and reloads playlists
- Rows for Playlists, Favourite Artists, Favourite albums and Podcasts
- "See all" next to each row opens a full list with a search box and a Shuffle all button
- Long-press a playlist and drag it to rearrange the row

### Favourites

- Heart tracks and albums
- Favourite artists with a button on the artist page, shown in a Favourite Artists row on Home
- Artist names are tappable links, including in the player
- Artist pages show top songs from the artist's most popular tracks that are in your library, with a "See all" for every album
- "See all" artists lists every artist you have played, ordered by play count

### Podcasts

- Search for podcasts, subscribe and play episodes
- Podcasts also appear in Search
- "Add to home" puts a podcast on Home, and the podcast row can be reordered

### Downloads and offline

- Download playlists, albums and whole artists, in FLAC or Opus
- Download a single track from the track menu
- Each track shows a download progress ring while downloading and a downloaded mark once it is saved
- Downloaded music plays from the device, and offline mode shows and plays only downloaded music
- Playlists open instantly from a saved copy and refresh in the background

### Player

- Full-screen player that tints itself from the album art, with a dark, glassy look
- Tap the artwork to open synced lyrics, which fill the screen width
- Stream quality (codec, bitrate and sample rate) shown under the artwork
- Shuffle and repeat
- Queue button on the right, with a queue you can reorder by dragging
- Your queue, current song and position are kept when you switch output devices or close and reopen the app
- Track menu on the player, in track lists and on search results: add to a playlist or the queue, download the track, and go to the album or artist. Long-press a track in a list to open it
- Reorder playlist tracks by dragging
- Playback keeps going in the background, with media notification controls. Tapping the notification opens the app

### Output and Cast

- Output picker listing this phone and Chromecast devices
- The phone keeps playing the queue silently while the Cast device gets the previous, current and next tracks. Play, pause, seek and track changes are mirrored in both directions
- Cast volume control

### Home-screen widget

- Play/pause and skip controls, in several sizes from compact to large
- Shows the last played track and album art, even when nothing is playing
- Recent albums in the larger sizes, and tapping one opens it in the app
- Follows the system light and dark theme, and tints itself from the album art while playing

### Android Auto

- Browse your library from the car display
- Discover section under Playlists with Recommended and Trending playlists

### Google TV and Android TV

- Appears in the TV launcher and is built for a remote control
- Sign in with Quick Connect or a username and password, with the login screen adjusted for the on-screen keyboard
- Browse and search albums, artists, playlists and podcasts, with Home, Search and Library tabs
- Side-by-side player panel next to every screen, with artwork, title, artist, progress, favourite, previous, play/pause and next. Select the artwork to open the full player
- Full-screen player with large artwork, stream quality, shuffle, previous, play/pause, next, repeat and a lyrics button, with Back in the top-left corner
- Synced lyrics shown beside the player
- Progress bar you can seek with the remote: left and right move 10 seconds, and holding moves 30 seconds
- Remote-friendly navigation with a visible selector on every control
- Artwork caches are capped to keep memory and storage use low

### LG webOS

- Sign in to your Jellyfin server, with an optional stored login and server sign-out
- Home with Discover mixes (Recommended, Global and per-country Trending) shown with cover art, plus Playlists and Podcasts
- Library tab with favourites and Shuffle play all
- Search and browse albums, artists, playlists and podcasts
- Now Playing with queue underneath, favourite, previous, play/pause, next and a lyrics button
- Full-screen synced lyrics mode
- Seek with the remote, or click or drag the progress bar with the Magic Remote pointer
- Podcast skip-back and skip-forward buttons
- Frosted mini player and a back button on every screen

### Other

- Automatic reconnect to the server every 30 seconds for 5 minutes, with a notification if it stays unreachable
- In-app update check against this repository's GitHub releases
- Built-in log viewer with a 2 or 20 minute range, copy and download. It also records crashes

## Install

Download the file for your device from the Releases page.

### Android phone or tablet

Install `museio-<version>.apk`. Android may ask you to allow installs from your browser or file manager. Google Play Protect may also ask you to scan the app, because it is not from the Play Store.

Museio needs Android 8.0 or newer and has been tested on Android 17. Blurred lyrics transitions need Android 12 or newer. On older versions they fade instead.

### Google TV and Android TV

Install `museio-google-tv-<version>.apk` on the TV, for example with a file manager app or `adb install`. The TV app installs alongside the phone app as `app.museio.tv`.

### LG webOS TV

Install `museio-lg-webos-<version>.ipk` on a TV in developer mode, for example with the webOS CLI: `ares-install museio-lg-webos-<version>.ipk`.

## Build and release

The Android apps are in `android/` (Kotlin and Jetpack Compose) as two flavors: `mobile` (app ID `app.museio`) and `tv` (app ID `app.museio.tv`). The LG webOS app is in `webos/`. Pushes that touch these folders build debug versions in GitHub Actions. The debug builds install alongside the release apps as `app.museio.debug` and `app.museio.tv.debug`.

To publish a release, either:

- Open Actions, choose "Release Museio APK", "Release Museio Google TV APK" or "Release Museio LG webOS IPK", click Run workflow and enter a version such as `0.3.0`
- Or push a tag that starts with `v`, such as `v0.3.0`, which runs all three workflows and takes the version from the tag

The workflows build the apps, sign and check the APKs, and attach every file to the same GitHub release.

Signing uses four repository secrets: `KEYSTORE_B64` (the base64-encoded keystore), `KEYSTORE_PASSWORD`, `KEY_ALIAS` and `KEY_PASSWORD`. Keep a backup of the keystore, because apps signed with a different key cannot update over existing installs.

To build locally you need JDK 17 and Gradle 9.9.4:

```bash
cd android
gradle assembleMobileDebug
gradle assembleTvDebug
```
