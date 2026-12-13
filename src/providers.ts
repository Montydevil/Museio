import * as mbz from './musicbrainz.js';

export type Engine = 'musicbrainz' | 'deezer';
export type AlbumLite = { id: string; title: string; artist: string; year: string; type: string; cover: string };
export type Track = { disc: number; number: number; title: string; lengthMs: number | null };
export type Album = AlbumLite & { tracks: Track[] };

export const CATALOGS = [
  { id: 'dz-charts', name: 'Deezer: Top albums' },
  { id: 'dz-new', name: 'Deezer: New releases' },
];

const DZ = 'https://api.deezer.com';
const HOUR = 60 * 60 * 1000;
const cache = new Map<string, { exp: number; v: any }>();

async function dz(path: string, ttl: number): Promise<any> {
  const hit = cache.get(path);
  if (hit && hit.exp > Date.now()) return hit.v;
  const res = await fetch(`${DZ}${path}`, { signal: AbortSignal.timeout(10000) });
  if (!res.ok) throw new Error(`Deezer ${res.status}`);
  const v: any = await res.json();
  if (v?.error) throw new Error(`Deezer: ${v.error.message ?? 'error'}`);
  cache.set(path, { exp: Date.now() + ttl, v });
  return v;
}

const dzLite = (a: any): AlbumLite => ({
  id: `dz:${a.id}`,
  title: a.title ?? '',
  artist: a.artist?.name ?? '',
  year: String(a.release_date ?? '').slice(0, 4),
  type: a.record_type ?? '',
  cover: a.cover_big ?? a.cover_medium ?? '',
});

const mbLite = (a: any): AlbumLite => ({
  id: `mb:${a.mbid}`,
  title: a.title,
  artist: a.artist,
  year: a.year,
  type: a.type,
  cover: a.cover,
});

export async function search(engines: Engine[], q: string): Promise<AlbumLite[]> {
  const list: Engine[] = engines.length ? engines : ['musicbrainz'];
  const results = await Promise.allSettled(
    list.map(async (e) =>
      e === 'deezer'
        ? ((await dz(`/search/album?q=${encodeURIComponent(q)}&limit=25`, HOUR)).data ?? []).map(dzLite)
        : (await mbz.searchAlbums(q)).map(mbLite),
    ),
  );
  const ok = results.flatMap((r) => (r.status === 'fulfilled' ? (r.value as AlbumLite[]) : []));
  if (!ok.length) {
    const bad = results.find((r) => r.status === 'rejected') as PromiseRejectedResult | undefined;
    if (bad) throw bad.reason;
  }
  return ok;
}

export async function getAlbum(id: string): Promise<Album> {
  if (id.startsWith('dz:')) {
    const d = await dz(`/album/${id.slice(3)}`, 24 * HOUR);
    const tracks: Track[] = (d.tracks?.data ?? []).map((t: any, i: number) => ({
      disc: t.disk_number ?? 1,
      number: i + 1,
      title: t.title,
      lengthMs: t.duration ? t.duration * 1000 : null,
    }));
    return { ...dzLite(d), tracks };
  }
  const mbid = id.replace(/^mb:/, '');
  const a = await mbz.getAlbum(mbid);
  return { id: `mb:${mbid}`, title: a.title, artist: a.artist, year: a.year, type: '', cover: a.cover, tracks: a.tracks };
}

export async function browse(id: string): Promise<AlbumLite[]> {
  if (id === 'dz-charts') return ((await dz('/chart/0/albums?limit=50', HOUR)).data ?? []).map(dzLite);
  if (id === 'dz-new') return ((await dz('/editorial/0/releases?limit=50', HOUR)).data ?? []).map(dzLite);
  return [];
}
