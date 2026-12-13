import { createHash } from 'node:crypto';
import { Readable } from 'node:stream';
import { type Decoded, type Fetcher, ydecode } from './nntp.js';
import { getSet, fetchNzb, type EnCreds } from './easynews.js';

const AUDIO = /\.(flac|mp3|m4a|aac|ogg|opus|wav)$/i;
const ARCHIVE = /\.(rar|r\d{2,3}|7z|zip)$/i;

type Seg = { n: number; bytes: number; id: string };
type UFile = { name: string; segs: Seg[]; size: number; partSize: number };
export type UJob = { id: string; files: UFile[]; cache: Map<string, Promise<Decoded>> };

const jobs = new Map<string, UJob>();

const unesc = (s: string) =>
  s.replace(/&quot;/g, '"').replace(/&lt;/g, '<').replace(/&gt;/g, '>').replace(/&apos;/g, "'").replace(/&amp;/g, '&');

function parseNzb(xml: string): { name: string; segs: Seg[] }[] {
  const files: { name: string; segs: Seg[] }[] = [];
  const fre = /<file\b([^>]*)>([\s\S]*?)<\/file>/gi;
  let m: RegExpExecArray | null;
  while ((m = fre.exec(xml))) {
    const subject = unesc(/subject="([^"]*)"/i.exec(m[1])?.[1] ?? '');
    const quoted = /"([^"]+)"/.exec(subject)?.[1] ?? subject;
    const name = quoted.split(/[\\/]/).pop() ?? quoted;
    const segs: Seg[] = [];
    const sre = /<segment\b([^>]*)>([^<]+)<\/segment>/gi;
    let s: RegExpExecArray | null;
    while ((s = sre.exec(m[2]))) {
      segs.push({
        n: Number(/number="(\d+)"/i.exec(s[1])?.[1] ?? 0),
        bytes: Number(/bytes="(\d+)"/i.exec(s[1])?.[1] ?? 0),
        id: s[2].trim(),
      });
    }
    segs.sort((a, b) => a.n - b.n);
    files.push({ name, segs });
  }
  return files;
}

export function getCachedJob(id: string): UJob | undefined {
  return jobs.get(id);
}

export async function loadJob(source: string, en?: EnCreds): Promise<UJob> {
  const id = createHash('sha1').update(source).digest('hex').slice(0, 16);
  const hit = jobs.get(id);
  if (hit) return hit;
  const all: { name: string; segs: Seg[] }[] = [];
  if (source.startsWith('easynews:')) {
    if (!en) throw new Error('The Easynews login is missing from this configuration');
    const items = getSet(source.slice(9));
    if (!items) throw new Error('Easynews results expired; search again');
    let next = 0;
    const worker = async () => {
      while (next < items.length) {
        const it = items[next++];
        try {
          const parsed = parseNzb(await fetchNzb(en, it))
            .filter((f) => f.segs.length)
            .sort((a, b) => b.segs.length - a.segs.length);
          if (parsed[0]) all.push({ name: `${it.filename}.${it.ext}`, segs: parsed[0].segs });
        } catch {
          /* skip files whose NZB could not be generated */
        }
      }
    };
    await Promise.all([worker(), worker(), worker()]);
    if (!all.length) throw new Error('Easynews returned no usable NZB files');
  } else {
    const res = await fetch(source, { signal: AbortSignal.timeout(20000) });
    if (!res.ok) throw new Error(`NZB download failed (${res.status})`);
    const xml = await res.text();
    if (!/<nzb/i.test(xml)) {
      throw new Error(`Indexer did not return an NZB: ${xml.slice(0, 120).replace(/\s+/g, ' ')}`);
    }
    all.push(...parseNzb(xml));
  }
  const audio = all.filter((f) => AUDIO.test(f.name) && f.segs.length);
  if (!audio.length) {
    const packed = all.some((f) => ARCHIVE.test(f.name));
    throw new Error(
      packed
        ? 'This release is packed in RAR/ZIP archives, which streaming does not support yet. Pick another release.'
        : 'No audio files found in this NZB (file names may be obfuscated).',
    );
  }
  audio.sort((a, b) => a.name.localeCompare(b.name, undefined, { numeric: true }));
  const job: UJob = {
    id,
    files: audio.map((f) => ({ name: f.name, segs: f.segs, size: 0, partSize: 0 })),
    cache: new Map(),
  };
  jobs.set(id, job);
  if (jobs.size > 20) {
    const k = jobs.keys().next().value;
    if (k) jobs.delete(k);
  }
  return job;
}

function segment(job: UJob, fx: Fetcher, file: UFile, i: number): Promise<Decoded> {
  const key = `${file.name}:${i}`;
  let p = job.cache.get(key);
  if (!p) {
    p = fx.body(file.segs[i].id).then((b) => {
      const d = ydecode(b);
      if (!d.data.length) throw new Error('Empty segment');
      return d;
    });
    job.cache.set(key, p);
    p.catch(() => job.cache.delete(key));
    if (job.cache.size > 48) {
      const k = job.cache.keys().next().value;
      if (k) job.cache.delete(k);
    }
  }
  return p;
}

async function ensureMeta(job: UJob, fx: Fetcher, f: UFile) {
  if (f.size) return;
  const d = await segment(job, fx, f, 0);
  f.size = d.total || d.data.length * f.segs.length;
  f.partSize = f.segs.length > 1 ? d.end - d.begin + 1 : f.size;
}

export function contentType(name: string): string {
  const e = name.toLowerCase().split('.').pop();
  return (
    ({ flac: 'audio/flac', mp3: 'audio/mpeg', m4a: 'audio/mp4', aac: 'audio/aac', ogg: 'audio/ogg', opus: 'audio/ogg', wav: 'audio/wav' } as Record<string, string>)[
      e ?? ''
    ] ?? 'application/octet-stream'
  );
}

export async function openFile(job: UJob, fx: Fetcher, idx: number, range?: string) {
  const f = job.files[idx];
  if (!f) throw new Error('No such file');
  await ensureMeta(job, fx, f);
  let start = 0;
  let end = f.size - 1;
  let partial = false;
  const m = /bytes=(\d*)-(\d*)/.exec(range ?? '');
  if (m && (m[1] || m[2])) {
    partial = true;
    if (m[1]) {
      start = Number(m[1]);
      if (m[2]) end = Math.min(end, Number(m[2]));
    } else {
      start = Math.max(0, f.size - Number(m[2]));
    }
  }
  if (start > end || start >= f.size) {
    return { status: 416, size: f.size, start, end, name: f.name, stream: null as Readable | null };
  }
  const first = Math.floor(start / f.partSize);
  const last = Math.floor(end / f.partSize);
  async function* gen() {
    for (let i = first; i <= last; i++) {
      for (let k = i + 1; k <= Math.min(last, i + 4); k++) segment(job, fx, f, k).catch(() => undefined);
      const d = await segment(job, fx, f, i);
      const s0 = d.begin - 1;
      const from = Math.max(start, s0) - s0;
      const to = Math.min(end, s0 + d.data.length - 1) - s0;
      if (to >= from) yield d.data.subarray(from, to + 1);
    }
  }
  return {
    status: partial ? 206 : 200,
    size: f.size,
    start,
    end,
    name: f.name,
    stream: Readable.from(gen(), { objectMode: false }) as Readable | null,
  };
}

export function describeJob(job: UJob) {
  return job.files.map((f, i) => ({ index: i, name: f.name, size: f.size }));
}
