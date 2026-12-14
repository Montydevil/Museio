# Museio

Museio is an Android music player for your own Jellyfin music library. Sign in to your server, and Museio streams your collection with a polished player, synced lyrics, Chromecast output and a home-screen widget.

> **100% vibe coded.** Every line of this app was written by AI, guided by prompts, with no hand-written code. It is a personal project, so expect rough edges and bugs, and do not rely on it for anything critical.

## What it does

### Your library

- Sign in to a Jellyfin server with a username and password, or with Quick Connect
- Browse albums, artists and playlists, and search the whole library
- Shuffle everything, or start from any album or track
- Home screen with recently played items and charts, plus recommendations based on what you listen to

### Player

- Full-screen player that tints itself from the album art, with a dark, glassy look
- Queue you can reorder, with a drag handle
- Synced lyrics view: the current line is highlighted and centred, and the others fade out as they get further away
- Playback keeps going in the background, with media notification controls

### Output and Cast

- Output picker listing this phone and Chromecast devices
- Hand playback to a Cast device and back, keeping your queue and position
- Cast volume control

### Home-screen widget

- Play/pause and skip controls, in several sizes from compact to large
- Shows the last played track and album art, even when nothing is playing
- Recent albums in the larger sizes, and tapping one opens it in the app
- Follows the system light and dark theme, and tints itself from the album art while playing
- Tapping Play when nothing is queued opens Museio

### Other

- In-app update check against this repository's GitHub releases
- Built-in log viewer for troubleshooting

## Install

Download the latest APK from the Releases page and install it. Android may ask you to allow installs from your browser or file manager. Google Play Protect may also ask you to scan the app, because it is not from the Play Store.

Museio needs Android 8.0 or newer. Blurred lyrics transitions need Android 12 or newer. On older versions they fade instead.

## Build and release

The app is in `android/` (package `app.museio`, Kotlin and Jetpack Compose). Pushes that touch `android/` build a debug APK in GitHub Actions.

To publish a release, open Actions, choose "Release Museio APK", click Run workflow and enter a version such as `0.6.0`. The workflow builds and signs the APK and attaches it to a new GitHub release.

Signing uses four repository secrets: `KEYSTORE_B64` (the base64-encoded keystore), `KEYSTORE_PASSWORD`, `KEY_ALIAS` and `KEY_PASSWORD`. Without them, local builds fall back to the default debug key. Keep a backup of the keystore, because apps signed with a different key cannot update over existing installs.

To build locally you need JDK 17 and Gradle 8.9:

```bash
cd android
gradle assembleDebug
```
