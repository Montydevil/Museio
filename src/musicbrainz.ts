import { config } from './config.js';

const BASE = 'https://musicbrainz.org/ws/2';
let last = 0;

async function mb(path: string): Promise<any> {
  // MusicBrainz allows ~1 request/second
  const wait = Math.max(0, last + 1100 - Date.now());
  if (wait) await new Promise((r) => setTimeout(r, wait));
  last = Date.now();
  const res = await fetch(`${BASE}${path}${path.includes('?') ? '&' : '?'}fmt=json`, {
    headers: { 'User-Agent': `aiomusic/0.1 ( ${config.mbContact} )` },
  });
  if (!res.ok) throw new Error(`MusicBrainz ${res.status}`);
  return res.json();
}

const cover = (mbid: string) => `https://coverartarchive.org/release-group/${mbid}/front-500`;

export async function searchAlbums(q: string) {
  const data = await mb(`/release-group?query=${encodeURIComponent(q)}&limit=20`);
  return (data['release-groups'] ?? []).map((g: any) => ({
    mbid: g.id,
    title: g.title,
    artist: g['artist-credit']?.map((a: any) => a.name).join('') ?? '',
    type: g['primary-type'] ?? '',
    year: (g['first-release-date'] ?? '').slice(0, 4),
    cover: cover(g.id),
  }));
}

export async function getAlbum(mbid: string) {
  const rg = await mb(`/release-group/${mbid}?inc=artist-credits+releases`);
  const releases: any[] = rg.releases ?? [];
  const pick = releases.find((r) => r.status === 'Official') ?? releases[0];
  let tracks: any[] = [];
  if (pick) {
    const rel = await mb(`/release/${pick.id}?inc=recordings`);
    tracks = (rel.media ?? []).flatMap((m: any) =>
      (m.tracks ?? []).map((t: any) => ({
        disc: m.position,
        number: t.position,
        title: t.title,
        lengthMs: t.length ?? null,
      })),
    );
  }
  return {
    mbid,
    title: rg.title,
    artist: rg['artist-credit']?.map((a: any) => a.name).join('') ?? '',
    year: (rg['first-release-date'] ?? '').slice(0, 4),
    cover: cover(mbid),
    tracks,
  };
}
