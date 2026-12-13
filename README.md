# aiomusic

Self-hosted music metadata + playback app, inspired by AIOMetadata/AIOStreams.

**Flow:** MusicBrainz search -> album/track metadata (Cover Art Archive art) -> Prowlarr search (torrent + usenet) -> ranked candidates (FLAC preferred) -> send to Torbox -> stream audio files via redirect. Your Torbox key stays on the server.

## Run

```bash
cp .env.example .env   # fill in keys
docker compose up -d --build
# open http://localhost:3000
```

Local dev: `npm install && npm run dev`.

## API

- `GET /api/search?q=` album search
- `GET /api/album/:mbid` tracks + cover
- `GET /api/sources?artist=&album=` ranked Prowlarr results
- `POST /api/resolve` `{protocol, magnet|nzbUrl}` -> Torbox job
- `GET /api/job/:kind/:id` status + audio files
- `GET /api/stream/:kind/:id/:file` redirect to Torbox stream

## Roadmap

- Map files to MusicBrainz tracks automatically
- Torbox cached-check to prefer instant results
- Library/playlists (SQLite), artist pages, Last.fm/ListenBrainz discovery
- OpenSubsonic API so Symfonium/Feishin can connect
- Stremio-style manifest shim (optional)

## Notes

Untested v0.1. Only use with content you have the right to access.
