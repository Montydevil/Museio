import { config } from './config.js';

const BASE = 'https://musicbrainz.org/ws/2';
const TTL_SEARCH = 60 * 60 * 1000;
const TTL_ALBUM = 24 * 60 * 60 * 1000;

let last = 0;
let blockedUntil = 0;
let chain: Promise<unknown> = Promise.resolve();
const cache = new Map<string, { exp: number; v: any }>();
const inflight = new Map<string, Promise<any>>();

if (/example\.com|^$/.test(config.mbContact)) {
  console.warn('MB_CONTACT is a placeholder; MusicBrainz may throttle requests. Set a real contact address.');
}

const blockedError = () =>
  new Error(`MusicBrainz is throttling this server; paused, retry in ${Math.ceil((blockedUntil - Date.now()) / 1000)}s`);

function mb(path: string, ttl: number): Promise<any> {
  const hit = cache.get(path);
  if (hit && hit.exp > Date.now()) return Promise.resolve(hit.v);
  const pending = inflight.get(path);
  if (pending) return pending;
  if (Date.now() < blockedUntil) return Promise.reject(blockedError());

  const run = chain
    .then(async () => {
      if (Date.now() < blockedUntil) throw blockedError();
      const wait = Math.max(0, last + 1100 - Date.now());
      if (wait) await new Promise((r) => setTimeout(r, wait));
      last = Date.now();
      const res = await fetch(`${BASE}${path}${path.includes('?') ? '&' : '?'}fmt=json`, {
        headers: { 'User-Agent': `aiomusic/0.3 ( ${config.mbContact} )` },
      });
      if (res.status === 503) {
        blockedUntil = Date.now() + 60_000;
        const body = (await res.text().catch(() => '')).replace(/\s+/g, ' ').slice(0, 200);
        throw new Error(`MusicBrainz 503: ${body || 'no details'}`);
      }
      if (!res.ok) throw new Error(`MusicBrainz ${res.status}`);
      const v = await res.json();
      cache.set(path, { exp: Date.now() + ttl, v });
      return v;
    })
    .finally(() => inflight.delete(path));

  inflight.set(path, run);
  chain = run.catch(() => undefined);
  return run;
}

const cover = (mbid: string) => `https://coverartarchive.org/release-group/${mbid}/front-500`;
const credit = (x: any) => x?.map((a: any) => a.name + (a.joinphrase ?? '')).join('') ?? '';

export async function searchAlbums(q: string) {
  const data = await mb(`/release-group?query=${encodeURIComponent(q.toLowerCase())}&limit=25`, TTL_SEARCH);
  return (data['release-groups'] ?? []).map((g: any) => ({
    mbid: g.id as string,
    title: g.title as string,
    artist: credit(g['artist-credit']),
    type: (g['primary-type'] ?? '') as string,
    year: (g['first-release-date'] ?? '').slice(0, 4) as string,
    cover: cover(g.id),
  }));
}

// One request per album: browse a single release of the release group with its tracklist.
export async function getAlbum(mbid: string) {
  const inc = 'inc=recordings+artist-credits&limit=1';
  let d = await mb(`/release?release-group=${mbid}&status=official&${inc}`, TTL_ALBUM);
  let rel = d.releases?.[0];
  if (!rel) {
    d = await mb(`/release?release-group=${mbid}&${inc}`, TTL_ALBUM);
    rel = d.releases?.[0];
  }
  if (!rel) throw new Error('No releases found for this album');
  const tracks = (rel.media ?? []).flatMap((m: any) =>
    (m.tracks ?? []).map((t: any) => ({
      disc: m.position as number,
      number: t.position as number,
      title: t.title as string,
      lengthMs: (t.length ?? null) as number | null,
    })),
  );
  return {
    mbid,
    title: rel.title as string,
    artist: credit(rel['artist-credit']),
    year: (rel.date ?? '').slice(0, 4) as string,
    cover: cover(mbid),
    tracks,
  };
}
