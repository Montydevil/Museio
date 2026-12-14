const UA = 'Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36';
const enc = encodeURIComponent;

export type SpTrack = { title: string; artist: string; durationMs: number | null };
export type SpPlaylist = { id: string; name: string; cover: string; maybeTruncated: boolean; tracks: SpTrack[] };

const plCache = new Map<string, { exp: number; v: SpPlaylist }>();
const dzCache = new Map<string, { exp: number; v: any }>();

export function parsePlaylistId(input: string): string | null {
  const m = input.match(/playlist[/:]([A-Za-z0-9]{22})/);
  if (m) return m[1];
  const s = input.trim();
  return /^[A-Za-z0-9]{22}$/.test(s) ? s : null;
}

const isTrack = (x: any) => !!x && typeof x === 'object' && typeof x.uri === 'string' && x.uri.startsWith('spotify:track:');

function findTracks(node: any, depth = 0): any[] | null {
  if (!node || typeof node !== 'object' || depth > 14) return null;
  if (Array.isArray(node)) {
    if (node.length && node.every(isTrack)) return node;
    for (const x of node) {
      const r = findTracks(x, depth + 1);
      if (r) return r;
    }
    return null;
  }
  for (const v of Object.values(node)) {
    const r = findTracks(v, depth + 1);
    if (r) return r;
  }
  return null;
}

export async function fetchPlaylist(id: string): Promise<SpPlaylist> {
  const hit = plCache.get(id);
  if (hit && hit.exp > Date.now()) return hit.v;
  const res = await fetch(`https://open.spotify.com/embed/playlist/${id}`, {
    headers: { 'User-Agent': UA, 'Accept-Language': 'en-US,en;q=0.9' },
    signal: AbortSignal.timeout(15000),
  });
  if (res.status === 404) throw new Error('Playlist not found or not public');
  if (!res.ok) throw new Error(`Spotify returned HTTP ${res.status}`);
  const html = await res.text();
  const a = html.indexOf('__NEXT_DATA__');
  const s = a < 0 ? -1 : html.indexOf('>', a) + 1;
  const e = s < 1 ? -1 : html.indexOf('</script>', s);
  if (e < 0) throw new Error('Spotify page had no playlist data (the playlist may be private)');
  let data: any;
  try {
    data = JSON.parse(html.slice(s, e));
  } catch {
    throw new Error('Could not read the Spotify page data');
  }
  const list = findTracks(data);
  if (!list) throw new Error('No tracks found (private playlist, or Spotify changed its page format)');
  const entity = data?.props?.pageProps?.state?.data?.entity;
  const nbsp = String.fromCharCode(160);
  const tracks: SpTrack[] = list
    .map((x: any) => ({
      title: String(x.title ?? '').trim(),
      artist: String(x.subtitle ?? '').split(nbsp).join(' ').trim(),
      durationMs: Number(x.duration) || null,
    }))
    .filter((t) => t.title);
  const v: SpPlaylist = {
    id,
    name: String(entity?.name ?? entity?.title ?? 'Spotify playlist'),
    cover: String(entity?.coverArt?.sources?.[0]?.url ?? ''),
    maybeTruncated: tracks.length >= 100,
    tracks,
  };
  plCache.set(id, { exp: Date.now() + 10 * 60_000, v });
  return v;
}

async function dzGet(path: string): Promise<any> {
  const hit = dzCache.get(path);
  if (hit && hit.exp > Date.now()) return hit.v;
  const res = await fetch(`https://api.deezer.com${path}`, { signal: AbortSignal.timeout(10000) });
  if (!res.ok) throw new Error(`Deezer ${res.status}`);
  const v: any = await res.json();
  if (v?.error) throw new Error(`Deezer: ${v.error.message ?? 'error'}`);
  dzCache.set(path, { exp: Date.now() + 3_600_000, v });
  return v;
}

const clean = (s: string) =>
  s.replace(/ *[(] *(feat|ft|with|from)[^)]*[)]/gi, '').replace(/ - (from|feat|with).*$/i, '').trim();
const nrm = (s: string) =>
  s.toLowerCase().replace(/['’`]/g, '').replace(/&/g, ' and ').replace(/[^\p{L}\p{N}]+/gu, ' ').trim();

export async function matchTrack(artist: string, title: string, ms: number | null) {
  const first = artist.split(',')[0].trim();
  const ct = clean(title);
  const nt = nrm(ct);
  const na = nrm(first);
  const queries = [
    `/search/track?q=artist:%22${enc(first)}%22%20track:%22${enc(ct)}%22&limit=10`,
    `/search/track?q=${enc(`${first} ${ct}`)}&limit=10`,
  ];
  for (const q of queries) {
    const data: any[] = (await dzGet(q)).data ?? [];
    let best: any = null;
    let bs = 0;
    for (const r of data) {
      const rt = nrm(clean(String(r.title ?? '')));
      const ra = nrm(String(r.artist?.name ?? ''));
      const close = !!(ms && r.duration && Math.abs(r.duration * 1000 - ms) <= 3000);
      let s = 0;
      if (rt === nt) s += 4;
      else if (nt && rt && (rt.startsWith(nt) || nt.startsWith(rt))) s += 1;
      else continue;
      if (na && ra && (ra === na || ra.includes(na) || na.includes(ra))) s += 3;
      else if (!(rt === nt && close)) continue;
      if (close) s += 1;
      if (s > bs) {
        bs = s;
        best = r;
      }
    }
    if (best) {
      return {
        albumId: `dz:${best.album?.id}`,
        albumTitle: String(best.album?.title ?? ''),
        cover: String(best.album?.cover_medium ?? ''),
        trackTitle: String(best.title ?? ''),
        artist: String(best.artist?.name ?? ''),
      };
    }
  }
  return { albumId: null };
}

export function registerSpotify(app: any, userCfg: (req: any) => unknown, fail: (code: number, msg: string) => Error) {
  app.get('/:cfg/spotify/playlist', async (req: any) => {
    userCfg(req);
    const id = parsePlaylistId(String(req.query?.url ?? ''));
    if (!id) throw fail(400, 'Paste a Spotify playlist link (open.spotify.com/playlist/...)');
    try {
      return await fetchPlaylist(id);
    } catch (e: any) {
      throw fail(502, e.message);
    }
  });
  app.get('/:cfg/spotify/match', async (req: any) => {
    userCfg(req);
    const q = req.query ?? {};
    const title = String(q.title ?? '').slice(0, 300);
    if (!title) throw fail(400, 'Missing title');
    try {
      return await matchTrack(String(q.artist ?? '').slice(0, 300), title, Number(q.ms) || null);
    } catch (e: any) {
      throw fail(502, e.message);
    }
  });
}
