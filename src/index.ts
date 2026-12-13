import Fastify from 'fastify';
import fastifyStatic from '@fastify/static';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { config } from './config.js';
import { seal, unseal } from './crypto.js';
import { search, getAlbum, browse, CATALOGS, type Engine, type AlbumLite } from './providers.js';
import { searchAll, type UserConfig, type Candidate } from './indexers.js';
import { addJob, getJob, cachedSet, streamUrl, searchLibrary, type Kind } from './torbox.js';

type Cfg = UserConfig & {
  useLibrary?: boolean;
  searchEngines?: Engine[];
  catalogs?: { id: string; enabled: boolean }[];
};

const app = Fastify({ logger: { redact: ['req.url'] }, trustProxy: true, maxParamLength: 5000 });
const here = path.dirname(fileURLToPath(import.meta.url));

app.addHook('onRequest', async (req, reply) => {
  reply.header('Access-Control-Allow-Origin', '*');
  reply.header('Access-Control-Allow-Headers', '*');
  if (req.method === 'OPTIONS') reply.code(204).send();
});

const fail = (code: number, msg: string) => Object.assign(new Error(msg), { statusCode: code });
const strip = (s: string) => s.replace(/\.json$/, '');
const baseOf = (req: any) => config.baseUrl || `${req.protocol}://${req.headers.host}`;

function userCfg(req: any): Cfg {
  try {
    return unseal<Cfg>(req.params.cfg);
  } catch {
    throw fail(400, 'Invalid config in URL');
  }
}

function assertUrl(u: string) {
  let url: URL;
  try {
    url = new URL(u);
  } catch {
    throw fail(400, 'Invalid indexer URL');
  }
  if (!/^https?:$/.test(url.protocol)) throw fail(400, 'Indexer URL must be http(s)');
  if (process.env.ALLOW_PRIVATE_URLS === 'true') return;
  const h = url.hostname.toLowerCase();
  const priv =
    h === 'localhost' || h === '[::1]' || !h.includes('.') || h.endsWith('.local') || h.endsWith('.internal') ||
    /^(127|10|0)\./.test(h) || /^192\.168\./.test(h) || /^172\.(1[6-9]|2\d|3[01])\./.test(h) || /^169\.254\./.test(h);
  if (priv) throw fail(400, 'Private/local indexer URLs are disabled on this server (set ALLOW_PRIVATE_URLS=true to allow)');
}

function normalize(b: any): Cfg {
  if (!b?.torboxKey || typeof b.torboxKey !== 'string' || !b.torboxKey.trim()) throw fail(400, 'Torbox API key is required');
  const indexers = (Array.isArray(b.indexers) ? b.indexers : []).slice(0, 10).map((ix: any) => ({
    type: ix.type,
    url: String(ix.url ?? '').trim(),
    apiKey: String(ix.apiKey ?? '').trim(),
    name: ix.name ? String(ix.name).slice(0, 40) : undefined,
  }));
  for (const ix of indexers) {
    if (!['newznab', 'torznab'].includes(ix.type) || !ix.apiKey) throw fail(400, 'Each indexer needs a type and an API key');
    assertUrl(ix.url);
  }
  const searchEngines: Engine[] = (Array.isArray(b.searchEngines) ? b.searchEngines : []).filter(
    (e: string) => e === 'musicbrainz' || e === 'deezer',
  );
  const known = CATALOGS.map((c) => c.id);
  const catalogs = (Array.isArray(b.catalogs) ? b.catalogs : [])
    .filter((c: any) => known.includes(c.id))
    .map((c: any) => ({ id: c.id as string, enabled: c.enabled !== false }));
  for (const id of known) if (!catalogs.find((c: any) => c.id === id)) catalogs.push({ id, enabled: true });
  return {
    torboxKey: b.torboxKey.trim(),
    indexers,
    preferFlac: b.preferFlac !== false,
    useLibrary: b.useLibrary !== false,
    searchEngines: searchEngines.length ? searchEngines : ['musicbrainz'],
    catalogs,
  };
}

const norm = (s: string) => s.toLowerCase().replace(/[^a-z0-9 ]+/g, ' ');
function relevant(title: string, album: string): boolean {
  const words = norm(album).split(/\s+/).filter((w) => w.length > 1);
  if (!words.length) return true;
  const t = norm(title);
  return words.filter((w) => t.includes(w)).length / words.length >= 0.7;
}

function rank(c: Candidate, cached: boolean, preferFlac: boolean): number {
  const t = c.title.toLowerCase();
  let s = 0;
  if (t.includes('flac')) s += preferFlac ? 50 : 20;
  else if (/320|v0/.test(t)) s += 30;
  else if (t.includes('mp3')) s += 15;
  if (/discography|collection|anthology/.test(t)) s -= 60;
  s += Math.min(c.seeders, 50) / 5;
  if (c.kind === 'usenet') s += 10;
  if (cached) s += 100;
  return s;
}

const trackNo = (name: string) => Number(name.match(/^\D*?(\d{1,3})\b/)?.[1]) || null;
const toMeta = (a: AlbumLite) => ({
  id: a.id,
  type: 'album',
  name: a.title,
  artist: a.artist,
  year: a.year,
  albumType: a.type,
  poster: a.cover,
});

app.get('/health', async () => ({ ok: true }));

app.post('/api/configure', async (req) => {
  const cfg = normalize(req.body);
  return { manifestUrl: `${baseOf(req)}/${seal(cfg)}/manifest.json` };
});

app.post('/api/load', async (req) => {
  const u = String((req.body as any)?.manifestUrl ?? '');
  const m = u.match(/\/([^/]+)\/manifest\.json/);
  if (!m) throw fail(400, 'Not a manifest URL');
  try {
    return { config: unseal<Cfg>(m[1]) };
  } catch {
    throw fail(400, 'Could not decrypt this URL (different server, or SECRET_KEY changed)');
  }
});

app.post('/api/test/torbox', async (req) => {
  const key = String((req.body as any)?.key ?? '').trim();
  if (!key) return { ok: false, message: 'Enter a key first' };
  try {
    const res = await fetch('https://api.torbox.app/v1/api/user/me', {
      headers: { Authorization: `Bearer ${key}` },
      signal: AbortSignal.timeout(10000),
    });
    const j: any = await res.json().catch(() => ({}));
    if (!res.ok || j.success === false) return { ok: false, message: j.detail ?? `HTTP ${res.status}` };
    const email = j.data?.email as string | undefined;
    return { ok: true, message: email ? `Connected as ${email.replace(/^(.).*(@.*)$/, '$1***$2')}` : 'Connected' };
  } catch (e: any) {
    return { ok: false, message: e.message };
  }
});

app.post('/api/test/indexer', async (req) => {
  const b = req.body as any;
  try {
    assertUrl(String(b?.url ?? ''));
    let base = String(b.url).trim().replace(/\/$/, '');
    if (!base.endsWith('/api')) base += '/api';
    const res = await fetch(`${base}?t=caps&apikey=${encodeURIComponent(String(b.apiKey ?? ''))}`, {
      signal: AbortSignal.timeout(10000),
    });
    const t = await res.text();
    if (!res.ok) return { ok: false, message: `HTTP ${res.status}` };
    const err = t.match(/<error[^>]*description="([^"]*)"/i);
    if (err) return { ok: false, message: err[1] };
    if (!/<caps/i.test(t)) return { ok: false, message: 'Not a Newznab/Torznab response' };
    return { ok: true, message: 'Connected' };
  } catch (e: any) {
    return { ok: false, message: e.message };
  }
});

app.get('/:cfg/manifest.json', async (req) => {
  const cfg = userCfg(req);
  const names = Object.fromEntries(CATALOGS.map((c) => [c.id, c.name]));
  return {
    id: 'community.aiomusic',
    version: '0.4.0',
    name: 'AIOMusic',
    description: 'Music catalogs, metadata and Torbox-backed streams',
    resources: ['catalog', 'meta', 'stream'],
    types: ['album'],
    idPrefixes: ['mb:', 'dz:'],
    catalogs: [
      { type: 'album', id: 'search', name: 'Search', extra: [{ name: 'search', isRequired: true }] },
      ...(cfg.catalogs ?? [])
        .filter((c) => c.enabled && names[c.id])
        .map((c) => ({ type: 'album', id: c.id, name: names[c.id], extra: [{ name: 'skip' }] })),
    ],
    behaviorHints: { configurable: true, configurationRequired: false },
  };
});

app.get('/:cfg/catalog/:type/:id', async (req) => {
  const cfg = userCfg(req);
  const id = strip((req.params as any).id);
  if (id === 'search') {
    const q = String((req.query as any).search ?? '').trim();
    if (!q) return { metas: [] };
    return { metas: (await search(cfg.searchEngines ?? ['musicbrainz'], q)).map(toMeta) };
  }
  const on = (cfg.catalogs ?? []).find((c) => c.id === id && c.enabled);
  if (!on) return { metas: [] };
  return { metas: (await browse(id)).map(toMeta) };
});

app.get('/:cfg/meta/album/:id', async (req) => {
  userCfg(req);
  const a = await getAlbum(strip((req.params as any).id));
  return {
    meta: { id: a.id, type: 'album', name: a.title, artist: a.artist, year: a.year, poster: a.cover, tracks: a.tracks },
  };
});

app.get('/:cfg/stream/album/:id', async (req) => {
  const cfg = userCfg(req);
  const cfgParam = (req.params as any).cfg;
  const album = await getAlbum(strip((req.params as any).id));
  const base = baseOf(req);

  const [library, indexed] = await Promise.all([
    cfg.useLibrary === false ? Promise.resolve([]) : searchLibrary(cfg.torboxKey, album.artist, album.title).catch(() => []),
    searchAll(cfg.indexers ?? [], album.artist, album.title),
  ]);

  const libStreams = library.map((l) => ({
    name: `${l.kind} (your Torbox library)`,
    description: l.name,
    kind: l.kind,
    cached: true,
    size: l.size,
    seeders: 0,
    indexer: 'Torbox library',
    resolveUrl: `${base}/${cfgParam}/resolve/${seal({ kind: l.kind, id: l.id })}`,
  }));

  const found = indexed.filter((c) => relevant(c.title, album.title));
  const hashes = found.filter((c) => c.infoHash).map((c) => c.infoHash as string).slice(0, 40);
  const cached = await cachedSet(cfg.torboxKey, hashes);
  const idxStreams = found
    .map((c) => {
      const isCached = !!c.infoHash && cached.has(c.infoHash);
      return { c, isCached, score: rank(c, isCached, cfg.preferFlac !== false) };
    })
    .sort((a, b) => b.score - a.score)
    .slice(0, 20)
    .map(({ c, isCached }) => ({
      name: `${c.kind}${isCached ? ' (cached)' : ''}`,
      description: c.title,
      kind: c.kind,
      cached: isCached,
      size: c.size,
      seeders: c.seeders,
      indexer: c.indexer,
      resolveUrl: `${base}/${cfgParam}/resolve/${seal({ kind: c.kind, source: c.source })}`,
    }));

  return { streams: [...libStreams, ...idxStreams] };
});

async function jobView(req: any, cfg: Cfg, kind: Kind, id: string) {
  const j = await getJob(cfg.torboxKey, kind, id);
  const base = baseOf(req);
  return {
    kind,
    id,
    status: j.status,
    finished: j.finished,
    progress: j.progress,
    jobUrl: `${base}/${req.params.cfg}/job/${kind}/${id}`,
    tracks: j.files.map((f) => ({
      name: f.name,
      trackNumber: trackNo(f.name),
      size: f.size,
      url: `${base}/${req.params.cfg}/file/${kind}/${id}/${f.id}`,
    })),
  };
}

app.get('/:cfg/resolve/:payload', async (req) => {
  const cfg = userCfg(req);
  let p: { kind: Kind; source?: string; id?: string };
  try {
    p = unseal(strip((req.params as any).payload));
  } catch {
    throw fail(400, 'Invalid source payload');
  }
  const id = p.id ?? (p.source ? await addJob(cfg.torboxKey, p.kind, p.source) : '');
  if (!id) throw fail(400, 'Payload has no source');
  return jobView(req, cfg, p.kind, id);
});

app.get('/:cfg/job/:kind/:id', async (req) => {
  const cfg = userCfg(req);
  const { kind, id } = req.params as any;
  if (kind !== 'torrent' && kind !== 'usenet') throw fail(400, 'bad kind');
  return jobView(req, cfg, kind, id);
});

app.get('/:cfg/file/:kind/:id/:file', async (req, reply) => {
  const cfg = userCfg(req);
  const { kind, id, file } = req.params as any;
  if (kind !== 'torrent' && kind !== 'usenet') throw fail(400, 'bad kind');
  const url = await streamUrl(cfg.torboxKey, kind, id, file);
  return reply.redirect(url);
});

app.register(fastifyStatic, { root: path.join(here, '..', 'public') });

app.listen({ port: config.port, host: '0.0.0.0' });
