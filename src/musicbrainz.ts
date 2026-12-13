import { config } from './config.js';

const BASE = 'https://musicbrainz.org/ws/2';
let last = 0;
let chain: Promise<unknown> = Promise.resolve();
const cache = new Map<string, { t: number; v: any }>();

function mb(path: string): Promise<any> {
  const hit = cache.get(path);
  if (hit && Date.now() - hit.t < 10 * 60 * 1000) return Promise.resolve(hit.v);
  const run = chain.then(async () => {
    for (let attempt = 1; attempt <= 3; attempt++) {
      const wait = Math.max(0, last + 1100 - Date.now());
      if (wait) await new Promise((r) => setTimeout(r, wait));
      last = Date.now();
      const res = await fetch(`${BASE}${path}${path.includes('?') ? '&' : '?'}fmt=json`, {
        headers: { 'User-Agent': `aiomusic/0.3 ( ${config.mbContact} )` },
      });
      if (res.status === 503 && attempt < 3) {
        await new Promise((r) => setTimeout(r, 2000 * attempt));
        continue;
      }
      if (!res.ok) throw new Error(`MusicBrainz ${res.status}`);
      const v = await res.json();
      cache.set(path, { t: Date.now(), v });
      return v;
    }
    throw new Error('MusicBrainz unavailable');
  });
  chain = run.catch(() => undefined);
  return run;
}

const cover = (mbid: string) => `https://coverartarchive.org/release-group/${mbid}/front-500`;
const credit = (x: any) => x?.map((a: any) => a.name + (a.joinphrase ?? '')).join('') ?? '';

export async function searchAlbums(q: string) {
  const data = await mb(`/release-group?query=${encodeURIComponent(q)}&limit=25`);
  return (data['release-groups'] ?? []).map((g: any) => ({
    mbid: g.id as string,
    title: g.title as string,
    artist: credit(g['artist-credit']),
    type: (g['primary-type'] ?? '') as string,
    year: (g['first-release-date'] ?? '').slice(0, 4) as string,
    cover: cover(g.id),
  }));
}

export async function getAlbum(mbid: string) {
  const rg = await mb(`/release-group/${mbid}?inc=artist-credits+releases`);
  const releases: any[] = rg.releases ?? [];
  const pick = releases.find((r) => r.status === 'Official') ?? releases[0];
  let tracks: { disc: number; number: number; title: string; lengthMs: number | null }[] = [];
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
    title: rg.title as string,
    artist: credit(rg['artist-credit']),
    year: (rg['first-release-date'] ?? '').slice(0, 4) as string,
    cover: cover(mbid),
    tracks,
  };
}
