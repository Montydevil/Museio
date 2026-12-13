import Fastify from 'fastify';
import fastifyStatic from '@fastify/static';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { config } from './config.js';
import { searchAlbums, getAlbum } from './musicbrainz.js';
import { searchIndexers } from './prowlarr.js';
import { addJob, getJob, streamUrl, type Kind } from './torbox.js';

const app = Fastify({ logger: true });
const here = path.dirname(fileURLToPath(import.meta.url));

app.addHook('onRequest', async (req, reply) => {
  if (!config.appToken || !req.url.startsWith('/api/')) return;
  const given = (req.headers['x-app-token'] as string) ?? (req.query as any)?.token;
  if (given !== config.appToken) reply.code(401).send({ error: 'unauthorized' });
});

app.get('/api/search', async (req) => searchAlbums(String((req.query as any).q ?? '')));
app.get('/api/album/:mbid', async (req) => getAlbum((req.params as any).mbid));

app.get('/api/sources', async (req) => {
  const { artist, album } = req.query as any;
  return searchIndexers(artist, album);
});

app.post('/api/resolve', async (req, reply) => {
  const { protocol, magnet, nzbUrl } = req.body as any;
  const kind: Kind = protocol === 'usenet' ? 'usenet' : 'torrent';
  const source = kind === 'usenet' ? nzbUrl : magnet;
  if (!source) return reply.code(400).send({ error: 'missing source' });
  const id = await addJob(kind, source);
  return { kind, id };
});

app.get('/api/job/:kind/:id', async (req) => {
  const { kind, id } = req.params as any;
  return getJob(kind, id);
});

app.get('/api/stream/:kind/:id/:file', async (req, reply) => {
  const { kind, id, file } = req.params as any;
  const url = await streamUrl(kind, id, file);
  return reply.redirect(url);
});

app.register(fastifyStatic, { root: path.join(here, '..', 'public') });

app.listen({ port: config.port, host: '0.0.0.0' });
