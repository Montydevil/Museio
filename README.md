# aiomusic

Addon-style music backend inspired by AIOMetadata/AIOStreams. No self-hosting needed on the user side: each user generates a manifest URL containing their own encrypted config (Torbox key + Newznab/Torznab indexers) and pastes it into a music app.

## How it works

- `GET /` config page -> `POST /api/configure` -> `https://host/<encrypted-config>/manifest.json`
- `GET /:cfg/manifest.json` addon manifest
- `GET /:cfg/catalog/album/search?search=<q>` MusicBrainz album search
- `GET /:cfg/meta/album/mb:<mbid>` album + tracklist + cover art
- `GET /:cfg/stream/album/mb:<mbid>` ranked sources (FLAC preferred, Torbox-cached first) with `resolveUrl`
- `GET /:cfg/resolve/<payload>` adds the source to the user's Torbox, returns status + `jobUrl` + track URLs
- `GET /:cfg/job/:kind/:id` poll until `finished` / tracks appear
- `GET /:cfg/file/:kind/:id/:fileId` redirects to a Torbox CDN link

Indexers: any Newznab (usenet) or Torznab (Jackett, Prowlarr) URL + API key. Prowlarr's per-indexer URLs work too.

## Run

```bash
cp .env.example .env     # set BASE_URL, SECRET_KEY, MB_CONTACT
docker compose up -d --build
```

Open `BASE_URL`, generate a manifest URL, then test:

```bash
curl "$MANIFEST_BASE/catalog/album/search?search=radiohead%20ok%20computer"
```

## Security

Manifest URLs contain the user's keys (encrypted with `SECRET_KEY`). Anyone holding a URL can use those keys. Do not log or share URLs. Changing `SECRET_KEY` invalidates all URLs.

## Roadmap

- Artist and track types, charts/new-release catalogs (ListenBrainz/Last.fm)
- Better file-to-track matching
- Torbox search API as an extra source
- Published Docker image (GHCR) for ElfHosted

Untested v0.2. Only use with content you have the right to access.
