# Museio

Museio is an Android music player for your own Jellyfin music library. It signs in to your server (password or Quick Connect), streams your collection, and adds a polished player, synced lyrics, Chromecast output and a home-screen widget. This repository also contains the optional aiomusic addon backend used for discovery and downloads.

## The Android app

The app lives in `android/` (package `app.museio`, Kotlin and Jetpack Compose, Android 8.0+).

- Jellyfin sign-in with username and password or Quick Connect
- Browse, search and shuffle your whole library
- Player with album-art tinting, queue, and a lyrics view that scrolls and highlights the synced line
- Output picker with Chromecast support, including handing playback between your phone and a Cast device
- Home-screen widget with playback controls, your last played track, and recent albums, in several sizes
- Charts and recommendations based on what you listen to
- In-app update check against this repository's GitHub releases

### Install

Download the latest APK from the Releases page and install it. Android may ask you to allow installs from your browser or file manager, and Google Play Protect may ask you to scan the app because it is not from the Play Store.

### Build and release

Pushes that touch `android/` build a debug APK in GitHub Actions. To publish a release, open Actions, choose "Release Museio APK", click Run workflow and enter a version such as `0.6.0`. The workflow builds and signs the APK and attaches it to a new GitHub release.

Signing uses four repository secrets: `KEYSTORE_B64` (the base64-encoded keystore), `KEYSTORE_PASSWORD`, `KEY_ALIAS` and `KEY_PASSWORD`. Without them, local builds fall back to the default debug key. Keep a backup of the keystore: apps signed with a different key cannot update over existing installs.

To build locally you need JDK 17 and Gradle 8.9:

```bash
cd android
gradle assembleDebug
```

## aiomusic addon backend

Addon-style music backend inspired by AIOMetadata/AIOStreams. No self-hosting needed on the user side: each user generates a manifest URL containing their own encrypted config (Torbox key + Newznab/Torznab indexers) and pastes it into a music app.

### How it works

- `GET /` config page -> `POST /api/configure` -> `https://host/<encrypted-config>/manifest.json`
- `GET /:cfg/manifest.json` addon manifest
- `GET /:cfg/catalog/album/search?search=<q>` MusicBrainz album search
- `GET /:cfg/meta/album/mb:<mbid>` album + tracklist + cover art
- `GET /:cfg/stream/album/mb:<mbid>` ranked sources (FLAC preferred, Torbox-cached first) with `resolveUrl`
- `GET /:cfg/resolve/<payload>` adds the source to the user's Torbox, returns status + `jobUrl` + track URLs
- `GET /:cfg/job/:kind/:id` poll until `finished` / tracks appear
- `GET /:cfg/file/:kind/:id/:fileId` redirects to a Torbox CDN link

Indexers: any Newznab (usenet) or Torznab (Jackett, Prowlarr) URL + API key. Prowlarr's per-indexer URLs work too.

### Run

```bash
cp .env.example .env     # set BASE_URL, SECRET_KEY, MB_CONTACT
docker compose up -d --build
```

Open `BASE_URL`, generate a manifest URL, then test:

```bash
curl "$MANIFEST_BASE/catalog/album/search?search=radiohead%20ok%20computer"
```

### Security

Manifest URLs contain the user's keys (encrypted with `SECRET_KEY`). Anyone holding a URL can use those keys. Do not log or share URLs. Changing `SECRET_KEY` invalidates all URLs.

### Roadmap

- Artist and track types, charts/new-release catalogs (ListenBrainz/Last.fm)
- Better file-to-track matching
- Torbox search API as an extra source
- Published Docker image (GHCR) for ElfHosted

Untested early release. Only use with content you have the right to access.
