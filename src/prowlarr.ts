import { config } from './config.js';

export type Candidate = {
  title: string;
  protocol: 'torrent' | 'usenet';
  size: number;
  seeders: number;
  magnet?: string;
  nzbUrl?: string;
  infoHash?: string;
  score: number;
};

function score(title: string, seeders: number, protocol: string): number {
  const t = title.toLowerCase();
  let s = 0;
  if (t.includes('flac')) s += 50;
  else if (/320|v0/.test(t)) s += 30;
  else if (t.includes('mp3')) s += 15;
  if (/discography|collection|anthology/.test(t)) s -= 40;
  s += Math.min(seeders, 50) / 5;
  if (protocol === 'usenet') s += 10;
  return s;
}

export async function searchIndexers(artist: string, album: string): Promise<Candidate[]> {
  if (!config.prowlarrUrl || !config.prowlarrKey) throw new Error('Prowlarr not configured');
  const q = encodeURIComponent(`${artist} ${album}`);
  const res = await fetch(`${config.prowlarrUrl}/api/v1/search?query=${q}&categories=3000&type=search`, {
    headers: { 'X-Api-Key': config.prowlarrKey },
  });
  if (!res.ok) throw new Error(`Prowlarr ${res.status}`);
  const rows: any[] = await res.json();
  return rows
    .map((r) => {
      const protocol = r.protocol === 'usenet' ? 'usenet' : 'torrent';
      const seeders = r.seeders ?? 0;
      return {
        title: r.title,
        protocol,
        size: r.size ?? 0,
        seeders,
        magnet: r.magnetUrl,
        nzbUrl: protocol === 'usenet' ? r.downloadUrl : undefined,
        infoHash: r.infoHash,
        score: score(r.title ?? '', seeders, protocol),
      } as Candidate;
    })
    .filter((c) => (c.protocol === 'usenet' ? !!c.nzbUrl : !!c.magnet || !!c.infoHash))
    .sort((a, b) => b.score - a.score)
    .slice(0, 25);
}
