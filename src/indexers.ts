export type IndexerCfg = { type: 'newznab' | 'torznab'; url: string; apiKey: string; name?: string };
export type UserConfig = { torboxKey: string; indexers: IndexerCfg[]; preferFlac?: boolean };

export type Candidate = {
  title: string;
  kind: 'torrent' | 'usenet';
  size: number;
  seeders: number;
  source: string;
  infoHash?: string;
  indexer: string;
};

const unesc = (s: string) => s.replace(/&amp;/g, '&').replace(/&lt;/g, '<').replace(/&gt;/g, '>').replace(/&quot;/g, '"');

function tag(x: string, t: string): string {
  const m = x.match(new RegExp(`<${t}[^>]*>([\\s\\S]*?)</${t}>`, 'i'));
  return m ? unesc(m[1].replace(/<!\[CDATA\[([\s\S]*?)\]\]>/g, '$1').trim()) : '';
}

function attr(x: string, name: string): string {
  const m = x.match(new RegExp(`<(?:torznab|newznab):attr\\s+name="${name}"\\s+value="([^"]*)"`, 'i'));
  return m ? unesc(m[1]) : '';
}

async function searchOne(ix: IndexerCfg, q: string): Promise<Candidate[]> {
  let base = ix.url.replace(/\/$/, '');
  if (!base.endsWith('/api')) base += '/api';
  const url = `${base}?t=search&q=${encodeURIComponent(q)}&cat=3000,3010,3040&limit=50&apikey=${encodeURIComponent(ix.apiKey)}`;
  const res = await fetch(url, { signal: AbortSignal.timeout(15000) });
  if (!res.ok) throw new Error(`${ix.name ?? ix.url} ${res.status}`);
  const xml = await res.text();
  const items = xml.split(/<item[ >]/i).slice(1);
  const out: Candidate[] = [];
  for (const it of items) {
    const title = tag(it, 'title');
    const encUrl = unesc(it.match(/<enclosure[^>]*\burl="([^"]+)"/i)?.[1] ?? '');
    const size = Number(it.match(/<enclosure[^>]*\blength="(\d+)"/i)?.[1] ?? attr(it, 'size') ?? 0) || Number(attr(it, 'size')) || 0;
    const name = ix.name ?? new URL(ix.url).hostname;
    if (ix.type === 'newznab') {
      const link = encUrl || tag(it, 'link');
      if (link) out.push({ title, kind: 'usenet', size, seeders: 0, source: link, indexer: name });
    } else {
      const hash = attr(it, 'infohash').toLowerCase();
      let magnet = attr(it, 'magneturl') || (encUrl.startsWith('magnet:') ? encUrl : '');
      if (!magnet && hash) magnet = `magnet:?xt=urn:btih:${hash}&dn=${encodeURIComponent(title)}`;
      if (magnet) out.push({ title, kind: 'torrent', size, seeders: Number(attr(it, 'seeders')) || 0, source: magnet, infoHash: hash || undefined, indexer: name });
    }
  }
  return out;
}

export async function searchAll(indexers: IndexerCfg[], artist: string, album: string): Promise<Candidate[]> {
  const q = `${artist} ${album}`;
  const results = await Promise.allSettled(indexers.map((ix) => searchOne(ix, q)));
  return results.flatMap((r) => (r.status === 'fulfilled' ? r.value : []));
}
