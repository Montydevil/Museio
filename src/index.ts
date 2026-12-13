import Fastify from 'fastify';
import fastifyStatic from '@fastify/static';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { config } from './config.js';
import { seal, unseal } from './crypto.js';
import { searchAlbums, getAlbum } from './musicbrainz.js';
import { searchAll, type UserConfig, type Candidate } from './indexers.js';
import { addJob, getJob, cachedSet, streamUrl, searchLibrary, type Kind } from './torbox.js';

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

function userCfg(req: any): UserConfig {
  try {
    return unseal<UserConfig>(req.params.cfg);
  } catch {
    throw fail(400, 'Invalid config in URL');
  }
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

app.get('/health', async () => ({ ok: true }));

app.post('/api/configure', async (req) => {
  const b = req.body as any;
  if (!b?.torboxKey || typeof b.torboxKey !== 'string') throw fail(400, 'torboxKey required');
  const indexers = Array.isArray(b.indexers) ? b.indexers.slice(0, 10) : [];
  for (const ix of indexers) {
    if (!['newznab', 'torznab'].includes(ix.type) || !/^https?:\/\//.test(ix.url ?? '') || !ix.apiKey) {
      throw fail(400, 'Each indexer needs type (newznab|torznab), http(s) url and apiKey');
    }
  }
  const cfg: UserConfig = { torboxKey: b.torboxKey.trim(), indexers, preferFlac: b.preferFlac !== false };
  return { manifestUrl: `${baseOf(req)}/${seal(cfg)}/manifest.json` };
});

app.get('/:cfg/manifest.json', async (req) => {
  userCfg(req);
  return {
    id: 'community.aiomusic',
    version: '0.3.0',
    name: 'AIOMusic',
    description: 'Music catalog, metadata and Torbox-backed streams',
    resources: ['catalog', 'meta', 'stream'],
    types: ['album'],
    idPrefixes: ['mb:'],
    catalogs: [
      { type: 'album', id: 'search', name: 'Search albums', extra: [{ name: 'search', isRequired: true }] },
    ],
    behaviorHints: { configurable: true, configurationRequired: false },
  };
});

app.get('/:cfg/catalog/:type/:id', async (req) => {
  userCfg(req);
  const q = String((req.query as any).search ?? '').trim();
  if (!q) return { metas: [] };
  const albums = await searchAlbums(q);
  return {
    metas: albums.map((a: any) => ({
      id: `mb:${a.mbid}`,
      type: 'album',
      name: a.title,
      artist: a.artist,
      year: a.year,
      albumType: a.type,
      poster: a.cover,
    })),
  };
});

app.get('/:cfg/meta/album/:id', async (req) => {
  userCfg(req);
  const mbid = strip((req.params as any).id).replace(/^mb:/, '');
  const a = await getAlbum(mbid);
  return {
    meta: {
      id: `mb:${mbid}`,
      type: 'album',
      name: a.title,
      artist: a.artist,
      year: a.year,
      poster: a.cover,
      tracks: a.tracks,
    },
  };
});

app.get('/:cfg/stream/album/:id', async (req) => {
  const cfg = userCfg(req);
  const cfgParam = (req.params as any).cfg;
  const mbid = strip((req.params as any).id).replace(/^mb:/, '');
  const album = await getAlbum(mbid);
  const base = baseOf(req);

  const [library, indexed] = await Promise.all([
    searchLibrary(cfg.torboxKey, album.artist, album.title).catch(() => []),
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

async function jobView(req: any, cfg: UserConfig, kind: Kind, id: string) {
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
