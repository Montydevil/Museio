import Fastify from 'fastify';
import fastifyStatic from '@fastify/static';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { config } from './config.js';
import { seal, unseal } from './crypto.js';
import { search, getAlbum, browse, CATALOGS, type Engine, type AlbumLite } from './providers.js';
import { searchAll, type UserConfig, type Candidate } from './indexers.js';
import { addJob, getJob, cachedSet, streamUrl, searchLibrary, type Kind } from './torbox.js';
import { fetcherFor, testNntp, type NntpCfg } from './nntp.js';
import { loadJob, getCachedJob, openFile, contentType, type UJob } from './usenet.js';
import { UUID_RE, createUser, getConfig, verify, updateUser, deleteUser } from './store.js';
import { searchEasynews, testEasynews, storeSet, type EnCreds, type EnItem } from './easynews.js';

type Cfg = UserConfig & {
  useLibrary?: boolean;
  searchEngines?: Engine[];
  catalogs?: { id: string; enabled: boolean }[];
  nntp?: NntpCfg[];
  easynews?: EnCreds;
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
  const p = String(req.params.cfg);
  if (UUID_RE.test(p)) {
    const c = getConfig<Cfg>(p);
    if (!c) throw fail(404, 'Unknown configuration');
    return c;
  }
  try {
    return unseal<Cfg>(p);
  } catch {
    throw fail(400, 'Invalid config in URL');
  }
}

function providers(cfg: Cfg): NntpCfg[] {
  const list = [...(cfg.nntp ?? [])];
  if (cfg.easynews && !list.some((p) => p.host === 'news.easynews.com')) {
    list.push({
      host: 'news.easynews.com',
      port: 563,
      ssl: true,
      user: cfg.easynews.username,
      pass: cfg.easynews.password,
      connections: 8,
    });
  }
  return list;
}

function assertUrl(u: string) {
  let url: URL;
  try {
    url = new URL(u);
  } catch {
    throw fail(400, 'Invalid URL');
  }
  if (!/^https?:$/.test(url.protocol)) throw fail(400, 'URL must be http(s)');
  if (process.env.ALLOW_PRIVATE_URLS === 'true') return;
  const h = url.hostname.toLowerCase();
  const priv =
    h === 'localhost' || h === '[::1]' || !h.includes('.') || h.endsWith('.local') || h.endsWith('.internal') ||
    /^(127|10|0)\./.test(h) || /^192\.168\./.test(h) || /^172\.(1[6-9]|2\d|3[01])\./.test(h) || /^169\.254\./.test(h);
  if (priv) throw fail(400, 'Private/local addresses are disabled on this server (set ALLOW_PRIVATE_URLS=true to allow)');
}

function normNntp(n: any): NntpCfg {
  const host = String(n?.host ?? '').trim().toLowerCase();
  const user = String(n?.user ?? '');
  const pass = String(n?.pass ?? '');
  if (!host || /[^a-z0-9.-]/.test(host)) throw fail(400, 'Invalid NNTP host');
  if (/[\r\n]/.test(user + pass)) throw fail(400, 'Invalid NNTP credentials');
  assertUrl(`https://${host}`);
  return {
    host,
    port: Number(n?.port) || 563,
    ssl: n?.ssl !== false,
    user,
    pass,
    connections: Math.min(30, Math.max(1, Number(n?.connections) || 8)),
  };
}

function normEasynews(e: any): EnCreds | undefined {
  const username = String(e?.username ?? '').trim().slice(0, 100);
  const password = String(e?.password ?? '').slice(0, 200);
  if (!username || !password) return undefined;
  if (/[\r\n]/.test(username + password)) throw fail(400, 'Invalid Easynews credentials');
  return { username, password };
}

function normalize(b: any): Cfg {
  const torboxKey = typeof b?.torboxKey === 'string' ? b.torboxKey.trim() : '';
  const nntp = (Array.isArray(b?.nntp) ? b.nntp : []).slice(0, 3).map(normNntp);
  const easynews = normEasynews(b?.easynews);
  if (!torboxKey && !nntp.length && !easynews) {
    throw fail(400, 'Add a Torbox key, an NNTP provider or an Easynews login');
  }
  const indexers = (Array.isArray(b?.indexers) ? b.indexers : []).slice(0, 10).map((ix: any) => ({
    type: ix.type,
    url: String(ix.url ?? '').trim(),
    apiKey: String(ix.apiKey ?? '').trim(),
    name: ix.name ? String(ix.name).slice(0, 40) : undefined,
  }));
  for (const ix of indexers) {
    if (!['newznab', 'torznab'].includes(ix.type) || !ix.apiKey) throw fail(400, 'Each indexer needs a type and an API key');
    assertUrl(ix.url);
  }
  const searchEngines: Engine[] = (Array.isArray(b?.searchEngines) ? b.searchEngines : []).filter(
    (e: string) => e === 'musicbrainz' || e === 'deezer',
  );
  const known = CATALOGS.map((c) => c.id);
  const catalogs = (Array.isArray(b?.catalogs) ? b.catalogs : [])
    .filter((c: any) => known.includes(c.id))
    .map((c: any) => ({ id: c.id as string, enabled: c.enabled !== false }));
  for (const id of known) if (!catalogs.find((c: any) => c.id === id)) catalogs.push({ id, enabled: true });
  return {
    torboxKey,
    indexers,
    nntp,
    easynews,
    preferFlac: b?.preferFlac !== false,
    useLibrary: b?.useLibrary !== false,
    searchEngines: searchEngines.length ? searchEngines : ['musicbrainz'],
    catalogs,
  };
}

const norm = (s: string) => s.toLowerCase().replace(/[^a-z0-9 ]+/g, ' ');
const normA = (s: string) => s.toLowerCase().replace(/['\u2019`]/g, '').replace(/[^a-z0-9]+/g, ' ').trim();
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

const fails = new Map<string, { n: number; until: number }>();
function checkLock(k: string) {
  const f = fails.get(k);
  if (f && f.until > Date.now()) throw fail(429, 'Too many failed attempts. Try again in a few minutes.');
}
function recordFail(k: string) {
  const f = fails.get(k) ?? { n: 0, until: 0 };
  f.n++;
  if (f.n >= 6) {
    f.until = Date.now() + 15 * 60_000;
    f.n = 0;
  }
  fails.set(k, f);
}
const created = new Map<string, { n: number; t: number }>();
function checkCreateRate(ip: string) {
  const now = Date.now();
  const h = created.get(ip);
  if (!h || now - h.t > 3_600_000) {
    created.set(ip, { n: 1, t: now });
    return;
  }
  if (++h.n > 10) throw fail(429, 'Too many configurations created from this address. Try again later.');
}
function auth(req: any): string {
  const b = req.body as any;
  const id = String(b?.uuid ?? '').trim().toLowerCase();
  const password = String(b?.password ?? '');
  const key = `${req.ip}:${id}`;
  checkLock(key);
  if (!UUID_RE.test(id) || !verify(id, password)) {
    recordFail(key);
    throw fail(401, 'Wrong UUID or password');
  }
  fails.delete(key);
  return id;
}
const manifestOf = (req: any, id: string) => `${baseOf(req)}/${id}/manifest.json`;

app.get('/health', async () => ({ ok: true }));

app.post('/api/account/create', async (req) => {
  const b = req.body as any;
  const password = String(b?.password ?? '');
  if (password.length < 8) throw fail(400, 'Password must be at least 8 characters');
  checkCreateRate(req.ip);
  const cfg = normalize(b?.config);
  try {
    const id = createUser(password, cfg);
    return { uuid: id, manifestUrl: manifestOf(req, id), config: cfg };
  } catch (e: any) {
    throw fail(500, `Could not store configuration: ${e.message}`);
  }
});

app.post('/api/account/login', async (req) => {
  const id = auth(req);
  return { uuid: id, manifestUrl: manifestOf(req, id), config: getConfig<Cfg>(id) };
});

app.post('/api/account/save', async (req) => {
  const id = auth(req);
  const b = req.body as any;
  const np = b?.newPassword ? String(b.newPassword) : undefined;
  if (np !== undefined && np.length < 8) throw fail(400, 'New password must be at least 8 characters');
  const cfg = normalize(b?.config);
  try {
    updateUser(id, cfg, np);
  } catch (e: any) {
    throw fail(500, `Could not store configuration: ${e.message}`);
  }
  return { ok: true, uuid: id, manifestUrl: manifestOf(req, id), config: cfg };
});

app.post('/api/account/delete', async (req) => {
  const id = auth(req);
  try {
    deleteUser(id);
  } catch (e: any) {
    throw fail(500, `Could not delete: ${e.message}`);
  }
  return { ok: true };
});

app.post('/api/configure', async (req) => {
  const cfg = normalize(req.body);
  return { manifestUrl: `${baseOf(req)}/${seal(cfg)}/manifest.json` };
});

app.post('/api/load', async (req) => {
  const u = String((req.body as any)?.manifestUrl ?? '');
  const m = u.match(/\/([^/]+)\/manifest\.json/);
  if (!m || UUID_RE.test(m[1])) throw fail(400, 'Not an older encrypted manifest URL. Use Log in with your UUID and password instead.');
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

app.post('/api/test/nntp', async (req) => {
  try {
    await testNntp(normNntp(req.body));
    return { ok: true, message: 'Connected and authenticated' };
  } catch (e: any) {
    return { ok: false, message: e.message };
  }
});

app.post('/api/test/easynews', async (req) => {
  const b = req.body as any;
  try {
    await testEasynews({ username: String(b?.username ?? '').trim(), password: String(b?.password ?? '') });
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
    version: '0.7.0',
    name: 'AIOMusic',
    description: 'Music catalogs, metadata and usenet/debrid streams',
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
  const canUsenet = providers(cfg).length > 0 || !!cfg.torboxKey;

  const [library, indexed, enItems] = await Promise.all([
    cfg.torboxKey && cfg.useLibrary !== false
      ? searchLibrary(cfg.torboxKey, album.artist, album.title).catch(() => [])
      : Promise.resolve([]),
    searchAll(cfg.indexers ?? [], album.artist, album.title),
    cfg.easynews
      ? searchEasynews(cfg.easynews, `${album.artist} ${album.title}`).catch(() => [] as EnItem[])
      : Promise.resolve([] as EnItem[]),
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

  const enStreams: any[] = [];
  if (cfg.easynews && enItems.length) {
    const artist = normA(String(album.artist).split(/,|&/)[0]);
    const seen = new Set<string>();
    const items = enItems
      .filter((i) => !artist || ` ${normA(`${i.subject} ${i.filename}`)} `.includes(` ${artist} `))
      .filter((i) => {
        const k = `${normA(i.filename)}.${i.ext}`;
        if (seen.has(k)) return false;
        seen.add(k);
        return true;
      })
      .sort((a, b) => Number(b.ext === 'flac') * (cfg.preferFlac !== false ? 1 : 0) - Number(a.ext === 'flac') * (cfg.preferFlac !== false ? 1 : 0))
      .slice(0, 60);
    if (items.length) {
      enStreams.push({
        name: 'usenet (Easynews)',
        description: `Easynews: ${album.artist} - ${album.title} (${items.length} audio files)`,
        kind: 'usenet',
        cached: false,
        size: items.reduce((s, i) => s + i.size, 0),
        seeders: 0,
        indexer: 'Easynews',
        resolveUrl: `${base}/${cfgParam}/resolve/${seal({ kind: 'usenet', source: `easynews:${storeSet(items)}` })}`,
      });
    }
  }

  const found = indexed.filter(
    (c) => relevant(c.title, album.title) && (c.kind === 'usenet' ? canUsenet : !!cfg.torboxKey),
  );
  const hashes = found.filter((c) => c.infoHash).map((c) => c.infoHash as string).slice(0, 40);
  const cached = cfg.torboxKey ? await cachedSet(cfg.torboxKey, hashes) : new Set<string>();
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

  return { streams: [...libStreams, ...enStreams, ...idxStreams] };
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

function nntpView(req: any, job: UJob) {
  const base = baseOf(req);
  return {
    kind: 'usenet',
    id: job.id,
    status: 'streaming',
    finished: true,
    progress: 1,
    jobUrl: `${base}/${req.params.cfg}/job/usenet/${job.id}`,
    tracks: job.files.map((f, i) => ({
      name: f.name,
      trackNumber: trackNo(f.name),
      size: f.size,
      url: `${base}/${req.params.cfg}/nntp/${job.id}/${i}`,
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
  if (p.kind === 'usenet' && p.source && providers(cfg).length) {
    try {
      return nntpView(req, await loadJob(p.source, cfg.easynews));
    } catch (e: any) {
      throw fail(422, e.message);
    }
  }
  if (!cfg.torboxKey) throw fail(400, 'This source needs a Torbox key (or an NNTP provider for usenet)');
  const id = p.id ?? (p.source ? await addJob(cfg.torboxKey, p.kind, p.source) : '');
  if (!id) throw fail(400, 'Payload has no source');
  return jobView(req, cfg, p.kind, id);
});

app.get('/:cfg/job/:kind/:id', async (req) => {
  const cfg = userCfg(req);
  const { kind, id } = req.params as any;
  if (kind !== 'torrent' && kind !== 'usenet') throw fail(400, 'bad kind');
  const nj = getCachedJob(id);
  if (nj) return nntpView(req, nj);
  if (!cfg.torboxKey) throw fail(404, 'Stream session expired; click the release again');
  return jobView(req, cfg, kind, id);
});

app.get('/:cfg/nntp/:job/:idx', async (req, reply) => {
  const cfg = userCfg(req);
  const { job: jid, idx } = req.params as any;
  const job = getCachedJob(jid);
  if (!job) throw fail(404, 'Stream session expired; click the release again');
  const provs = providers(cfg);
  if (!provs.length) throw fail(400, 'No NNTP provider configured');
  let r;
  try {
    r = await openFile(job, fetcherFor(provs), Number(idx), req.headers.range);
  } catch (e: any) {
    throw fail(502, `Usenet fetch failed: ${e.message}`);
  }
  if (!r.stream) {
    reply.code(416).header('Content-Range', `bytes */${r.size}`);
    return reply.send();
  }
  reply.code(r.status).headers({
    'Content-Type': contentType(r.name),
    'Accept-Ranges': 'bytes',
    'Content-Length': String(r.end - r.start + 1),
    'Cache-Control': 'no-store',
    ...(r.status === 206 ? { 'Content-Range': `bytes ${r.start}-${r.end}/${r.size}` } : {}),
  });
  return reply.send(r.stream);
});

app.get('/:cfg/file/:kind/:id/:file', async (req, reply) => {
  const cfg = userCfg(req);
  const { kind, id, file } = req.params as any;
  if (kind !== 'torrent' && kind !== 'usenet') throw fail(400, 'bad kind');
  if (!cfg.torboxKey) throw fail(400, 'Torbox key required');
  const url = await streamUrl(cfg.torboxKey, kind, id, file);
  return reply.redirect(url);
});

app.register(fastifyStatic, { root: path.join(here, '..', 'public') });

app.listen({ port: config.port, host: '0.0.0.0' });
