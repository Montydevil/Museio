import { randomBytes } from 'node:crypto';

const BASE = 'https://members.easynews.com';
const UA = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36';
const AUDIO_EXT = /^(flac|mp3|m4a|aac|ogg|opus|wav)$/;

export type EnCreds = { username: string; password: string };
export type EnItem = {
  hash: string;
  id?: string;
  filename: string;
  ext: string;
  sig?: string;
  size: number;
  subject: string;
};

const basic = (c: EnCreds) => `Basic ${Buffer.from(`${c.username}:${c.password}`).toString('base64')}`;

function parseItem(raw: any): EnItem | null {
  let hash = '';
  let id: string | undefined;
  let subject = '';
  let filename = '';
  let ext = '';
  let size = 0;
  let sig: string | undefined;
  if (Array.isArray(raw)) {
    if (raw.length < 12) return null;
    hash = String(raw[0] ?? '');
    subject = String(raw[6] ?? '');
    filename = String(raw[10] ?? '');
    ext = String(raw[11] ?? '');
    size = Number(raw[4]) || 0;
  } else if (raw && typeof raw === 'object') {
    hash = String(raw.hash ?? raw['0'] ?? raw.id ?? '');
    id = raw.id != null ? String(raw.id) : undefined;
    subject = String(raw.subject ?? raw['6'] ?? '');
    filename = String(raw.fn ?? raw['10'] ?? '');
    ext = String(raw.extension ?? raw.ext ?? raw['11'] ?? '');
    size = Number(raw.rawSize ?? raw.size) || 0;
    sig = raw.sig ? String(raw.sig) : undefined;
  } else {
    return null;
  }
  const e = ext.replace(/^\./, '').toLowerCase();
  if (!hash || !AUDIO_EXT.test(e)) return null;
  return { hash, id, filename, ext: e, sig, size, subject };
}

async function searchPage(c: EnCreds, query: string, withType: boolean): Promise<any> {
  const p = new URLSearchParams({ gps: query, pno: '1', u: '1', safeO: '0', s1: 'relevance', s1d: '-' });
  if (withType) p.set('fty[]', 'AUDIO');
  const res = await fetch(`${BASE}/3.0/api/search?${p.toString()}`, {
    headers: {
      Authorization: basic(c),
      Accept: 'application/json, text/javascript, */*; q=0.9',
      'User-Agent': UA,
    },
    signal: AbortSignal.timeout(20000),
  });
  if (res.status === 401 || res.status === 403) {
    throw new Error('Easynews authentication failed - check username/password');
  }
  if (!res.ok) throw new Error(`Easynews search failed: HTTP ${res.status}`);
  const raw = await res.text();
  if (!raw) return { data: [] };
  try {
    return JSON.parse(raw);
  } catch {
    throw new Error('Easynews returned an invalid response');
  }
}

export async function testEasynews(c: EnCreds): Promise<void> {
  if (!c.username || !c.password) throw new Error('Enter your Easynews username and password');
  await searchPage(c, 'test', false);
}

export async function searchEasynews(c: EnCreds, query: string): Promise<EnItem[]> {
  let json = await searchPage(c, query, true);
  let items = ((json?.data ?? []) as any[]).map(parseItem).filter(Boolean) as EnItem[];
  if (!items.length) {
    json = await searchPage(c, query, false);
    items = ((json?.data ?? []) as any[]).map(parseItem).filter(Boolean) as EnItem[];
  }
  return items;
}

export async function fetchNzb(c: EnCreds, it: EnItem): Promise<string> {
  const b64 = (s: string) => Buffer.from(s).toString('base64').replace(/=/g, '');
  const token = `${it.hash}|${b64(it.filename)}:${b64(it.ext)}`;
  const form = new URLSearchParams();
  form.set('autoNZB', '1');
  form.set(it.sig ? `0&sig=${it.sig}` : '0', token);
  const res = await fetch(`${BASE}/2.0/api/dl-nzb`, {
    method: 'POST',
    headers: {
      Authorization: basic(c),
      'Content-Type': 'application/x-www-form-urlencoded',
      Accept: 'application/x-nzb, */*',
      'User-Agent': UA,
    },
    body: form.toString(),
    signal: AbortSignal.timeout(20000),
  });
  if (res.status === 401 || res.status === 403) {
    throw new Error('Easynews authentication failed - check username/password');
  }
  if (!res.ok) throw new Error(`Easynews NZB fetch failed: HTTP ${res.status}`);
  const text = await res.text();
  if (!text.includes('<segment')) throw new Error('Easynews returned an empty NZB (no segments)');
  return text;
}

const sets = new Map<string, EnItem[]>();

export function storeSet(items: EnItem[]): string {
  const id = randomBytes(8).toString('hex');
  sets.set(id, items);
  if (sets.size > 30) {
    const k = sets.keys().next().value;
    if (k) sets.delete(k);
  }
  return id;
}

export function getSet(id: string): EnItem[] | undefined {
  return sets.get(id);
}
