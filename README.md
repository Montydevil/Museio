# Museio

Museio is an Android music player for your own Jellyfin music library. Sign in to your server, and Museio streams your collection with a polished player, synced lyrics, Chromecast output, offline downloads, podcasts and a home-screen widget.

> **100% vibe coded.** Every line of this app was written by AI, guided by prompts, with no hand-written code. It is a personal project, so expect rough edges and bugs, and do not rely on it for anything critical.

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

### Other

- Automatic reconnect to the server every 30 seconds for 5 minutes, with a notification if it stays unreachable
- In-app update check against this repository's GitHub releases
- Built-in log viewer with a 2 or 20 minute range, copy and download. It also records crashes

## Install

Download the latest APK from the Releases page and install it. Android may ask you to allow installs from your browser or file manager. Google Play Protect may also ask you to scan the app, because it is not from the Play Store.

Museio needs Android 8.0 or newer and has been tested on Android 17. Blurred lyrics transitions need Android 12 or newer. On older versions they fade instead.

## Build and release

The app is in `android/` (Kotlin and Jetpack Compose, app ID `app.museio`). Pushes that touch `android/` build a debug APK in GitHub Actions, which is saved as the `aiomusic-debug-apk` artifact on the run. The debug build installs alongside the release app as `app.museio.debug`.

To publish a release, either:

- Open Actions, choose "Release Museio APK", click Run workflow and enter a version such as `0.3.0`
- Or push a tag that starts with `v`, such as `v0.3.0`, and the version is taken from the tag

The workflow builds and signs the APK, checks it, and attaches it to a new GitHub release.

Signing uses four repository secrets: `KEYSTORE_B64` (the base64-encoded keystore), `KEYSTORE_PASSWORD`, `KEY_ALIAS` and `KEY_PASSWORD`. Keep a backup of the keystore, because apps signed with a different key cannot update over existing installs.

To build locally you need JDK 17 and Gradle 9.9.4:

```bash
cd android
gradle assembleDebug
```
