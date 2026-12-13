import { config } from './config.js';

const BASE = 'https://api.torbox.app/v1/api';
const AUDIO = /\.(flac|mp3|m4a|aac|ogg|opus|wav|alac)$/i;

async function tb(path: string, init: RequestInit = {}): Promise<any> {
  if (!config.torboxKey) throw new Error('TORBOX_API_KEY not set');
  const res = await fetch(`${BASE}${path}`, {
    ...init,
    headers: { Authorization: `Bearer ${config.torboxKey}`, ...(init.headers ?? {}) },
  });
  const json: any = await res.json().catch(() => ({}));
  if (!res.ok || json.success === false) throw new Error(`Torbox ${res.status}: ${json.detail ?? json.error ?? 'error'}`);
  return json.data;
}

export type Kind = 'torrent' | 'usenet';

export async function addJob(kind: Kind, source: string): Promise<string> {
  const form = new FormData();
  if (kind === 'torrent') {
    form.set('magnet', source);
    const d = await tb('/torrents/createtorrent', { method: 'POST', body: form });
    return String(d.torrent_id);
  }
  form.set('link', source);
  const d = await tb('/usenet/createusenetdownload', { method: 'POST', body: form });
  return String(d.usenetdownload_id);
}

export async function getJob(kind: Kind, id: string) {
  const path = kind === 'torrent' ? '/torrents/mylist' : '/usenet/mylist';
  const d = await tb(`${path}?id=${id}&bypass_cache=true`);
  const files = ((d?.files ?? []) as any[])
    .filter((f) => AUDIO.test(f.name ?? f.short_name ?? ''))
    .map((f) => ({ id: f.id, name: f.short_name ?? f.name, size: f.size }))
    .sort((a, b) => String(a.name).localeCompare(String(b.name), undefined, { numeric: true }));
  return {
    status: d?.download_state ?? 'unknown',
    finished: !!d?.download_finished,
    progress: d?.progress ?? 0,
    files,
  };
}

export async function streamUrl(kind: Kind, id: string, fileId: string): Promise<string> {
  const idParam = kind === 'torrent' ? 'torrent_id' : 'usenet_id';
  const path = kind === 'torrent' ? '/torrents/requestdl' : '/usenet/requestdl';
  return tb(`${path}?token=${encodeURIComponent(config.torboxKey)}&${idParam}=${id}&file_id=${fileId}`);
}
