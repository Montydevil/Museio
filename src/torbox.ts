const BASE = 'https://api.torbox.app/v1/api';
const AUDIO = /\.(flac|mp3|m4a|aac|ogg|opus|wav|alac)$/i;

export type Kind = 'torrent' | 'usenet';

async function tb(key: string, path: string, init: RequestInit = {}): Promise<any> {
  const res = await fetch(`${BASE}${path}`, {
    ...init,
    headers: { Authorization: `Bearer ${key}`, ...(init.headers ?? {}) },
  });
  const json: any = await res.json().catch(() => ({}));
  if (!res.ok || json.success === false) throw new Error(`Torbox ${res.status}: ${json.detail ?? json.error ?? 'error'}`);
  return json.data;
}

export async function addJob(key: string, kind: Kind, source: string): Promise<string> {
  const form = new FormData();
  if (kind === 'torrent') {
    form.set('magnet', source);
    const d = await tb(key, '/torrents/createtorrent', { method: 'POST', body: form });
    return String(d.torrent_id);
  }
  form.set('link', source);
  const d = await tb(key, '/usenet/createusenetdownload', { method: 'POST', body: form });
  return String(d.usenetdownload_id);
}

export async function getJob(key: string, kind: Kind, id: string) {
  const path = kind === 'torrent' ? '/torrents/mylist' : '/usenet/mylist';
  const d = await tb(key, `${path}?id=${id}&bypass_cache=true`);
  const files = ((d?.files ?? []) as any[])
    .filter((f) => AUDIO.test(f.name ?? f.short_name ?? ''))
    .map((f) => ({ id: f.id as number, name: (f.short_name ?? f.name) as string, size: f.size as number }))
    .sort((a, b) => a.name.localeCompare(b.name, undefined, { numeric: true }));
  return {
    status: (d?.download_state ?? 'unknown') as string,
    finished: !!d?.download_finished,
    progress: (d?.progress ?? 0) as number,
    files,
  };
}

export async function streamUrl(key: string, kind: Kind, id: string, fileId: string): Promise<string> {
  const idParam = kind === 'torrent' ? 'torrent_id' : 'usenet_id';
  const path = kind === 'torrent' ? '/torrents/requestdl' : '/usenet/requestdl';
  return tb(key, `${path}?token=${encodeURIComponent(key)}&${idParam}=${id}&file_id=${fileId}`);
}

export async function cachedSet(key: string, hashes: string[]): Promise<Set<string>> {
  if (!hashes.length) return new Set();
  try {
    const d = await tb(key, `/torrents/checkcached?format=list&hash=${hashes.join(',')}`);
    const arr: string[] = Array.isArray(d)
      ? d.map((x: any) => (typeof x === 'string' ? x : x?.hash))
      : Object.keys(d ?? {});
    return new Set(arr.filter(Boolean).map((h) => h.toLowerCase()));
  } catch {
    return new Set();
  }
}

export type LibraryItem = { id: string; kind: Kind; name: string; size: number };

async function libSearch(key: string, words: string[]): Promise<LibraryItem[]> {
  const q = words.join(' ').slice(0, 200);
  if (!q) return [];
  const d = await tb(key, `/downloads/search?query=${encodeURIComponent(q)}&type=torrent&type=usenet&limit=25`);
  return (Array.isArray(d) ? d : []).map((x: any) => ({
    id: String(x.id),
    kind: (x.download_type === 'usenet' ? 'usenet' : 'torrent') as Kind,
    name: String(x.name ?? ''),
    size: Number(x.size ?? 0),
  }));
}

// Searches the user's own Torbox account (torrents + usenet) by name and file name.
export async function searchLibrary(key: string, artist: string, album: string): Promise<LibraryItem[]> {
  const clean = (s: string) => s.replace(/[^\p{L}\p{N} ]+/gu, ' ').split(/\s+/).filter(Boolean);
  const a = clean(artist).slice(0, 3);
  const b = clean(album).slice(0, 7);
  const first = await libSearch(key, [...a, ...b].slice(0, 10));
  return first.length ? first : libSearch(key, b);
}
