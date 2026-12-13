import { randomUUID, randomBytes, scryptSync, timingSafeEqual } from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { seal, unseal } from './crypto.js';

const DIR = process.env.DATA_DIR || '/data';
const FILE = path.join(DIR, 'users.json');

type Rec = { salt: string; hash: string; cfg: string; created: number; updated: number };

let db: Record<string, Rec> = {};
try {
  db = JSON.parse(fs.readFileSync(FILE, 'utf8'));
} catch {
  db = {};
}

export const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

function persist() {
  fs.mkdirSync(DIR, { recursive: true });
  const tmp = `${FILE}.tmp`;
  fs.writeFileSync(tmp, JSON.stringify(db), { mode: 0o600 });
  fs.renameSync(tmp, FILE);
}

const hashPw = (pw: string, salt: string) => scryptSync(pw, Buffer.from(salt, 'hex'), 64).toString('hex');

export function createUser(password: string, cfg: unknown): string {
  const id = randomUUID();
  const salt = randomBytes(16).toString('hex');
  db[id] = { salt, hash: hashPw(password, salt), cfg: seal(cfg), created: Date.now(), updated: Date.now() };
  try {
    persist();
  } catch (e) {
    delete db[id];
    throw e;
  }
  return id;
}

export function getConfig<T>(id: string): T | null {
  const r = db[id.toLowerCase()];
  if (!r) return null;
  try {
    return unseal<T>(r.cfg);
  } catch {
    return null;
  }
}

export function verify(id: string, password: string): boolean {
  const r = db[id.toLowerCase()];
  if (!r) return false;
  const a = Buffer.from(hashPw(password, r.salt), 'hex');
  const b = Buffer.from(r.hash, 'hex');
  return a.length === b.length && timingSafeEqual(a, b);
}

export function updateUser(id: string, cfg: unknown, newPassword?: string) {
  const key = id.toLowerCase();
  const r = db[key];
  if (!r) throw new Error('Unknown user');
  const before = { ...r };
  r.cfg = seal(cfg);
  r.updated = Date.now();
  if (newPassword) {
    r.salt = randomBytes(16).toString('hex');
    r.hash = hashPw(newPassword, r.salt);
  }
  try {
    persist();
  } catch (e) {
    db[key] = before;
    throw e;
  }
}

export function deleteUser(id: string) {
  delete db[id.toLowerCase()];
  persist();
}
