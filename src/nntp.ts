import net from 'node:net';
import tls from 'node:tls';

export type NntpCfg = { host: string; port: number; ssl: boolean; user: string; pass: string; connections: number };

export class NntpError extends Error {
  constructor(public code: number, msg: string) {
    super(msg);
  }
}

class Conn {
  private sock!: net.Socket;
  private buf: Buffer = Buffer.alloc(0);
  private wake: (() => void) | null = null;
  closed = false;

  constructor(private cfg: NntpCfg) {}

  async open(): Promise<void> {
    await new Promise<void>((resolve, reject) => {
      const s: net.Socket = this.cfg.ssl
        ? tls.connect({ host: this.cfg.host, port: this.cfg.port, servername: this.cfg.host }, () => resolve())
        : net.connect({ host: this.cfg.host, port: this.cfg.port }, () => resolve());
      this.sock = s;
      s.setTimeout(30000, () => s.destroy(new Error('NNTP socket timeout')));
      s.on('data', (d: Buffer) => {
        this.buf = this.buf.length ? Buffer.concat([this.buf, d]) : d;
        this.wake?.();
      });
      s.on('error', (e) => {
        this.closed = true;
        this.wake?.();
        reject(e);
      });
      s.on('close', () => {
        this.closed = true;
        this.wake?.();
      });
    });
    const hello = await this.line();
    if (!/^20[01]/.test(hello)) throw new NntpError(Number(hello.slice(0, 3)), hello);
    if (this.cfg.user) {
      const r = await this.cmd(`AUTHINFO USER ${this.cfg.user}`, [381, 281]);
      if (r.startsWith('381')) await this.cmd(`AUTHINFO PASS ${this.cfg.pass}`, [281]);
    }
  }

  private async waitFor<T>(fn: () => T | null, ms: number): Promise<T> {
    const end = Date.now() + ms;
    for (;;) {
      const r = fn();
      if (r !== null) return r;
      if (this.closed) throw new Error('NNTP connection closed');
      if (Date.now() > end) throw new Error('NNTP timeout');
      await new Promise<void>((res) => {
        this.wake = res;
        setTimeout(res, 1000);
      });
    }
  }

  private line(): Promise<string> {
    return this.waitFor<string>(() => {
      const i = this.buf.indexOf('\r\n');
      if (i < 0) return null;
      const l = this.buf.toString('latin1', 0, i);
      this.buf = this.buf.subarray(i + 2);
      return l;
    }, 30000);
  }

  private multi(): Promise<Buffer> {
    return this.waitFor<Buffer>(() => {
      if (this.buf.length >= 3 && this.buf[0] === 0x2e && this.buf[1] === 0x0d && this.buf[2] === 0x0a) {
        this.buf = this.buf.subarray(3);
        return Buffer.alloc(0);
      }
      const i = this.buf.indexOf('\r\n.\r\n');
      if (i < 0) return null;
      const b = this.buf.subarray(0, i + 2);
      this.buf = this.buf.subarray(i + 5);
      return b;
    }, 60000);
  }

  async cmd(c: string, expect: number[]): Promise<string> {
    this.sock.write(`${c}\r\n`);
    const l = await this.line();
    const code = Number(l.slice(0, 3));
    if (!expect.includes(code)) throw new NntpError(code, l);
    return l;
  }

  async body(id: string): Promise<Buffer> {
    await this.cmd(`BODY <${id}>`, [222]);
    return this.multi();
  }

  close() {
    this.closed = true;
    this.sock?.destroy();
  }
}

type Waiter = { res: (c: Conn) => void; rej: (e: Error) => void };

class NntpPool {
  private idle: Conn[] = [];
  private live = 0;
  private waiters: Waiter[] = [];

  constructor(private cfg: NntpCfg) {}

  private async create(): Promise<Conn> {
    this.live++;
    const c = new Conn(this.cfg);
    try {
      await c.open();
      return c;
    } catch (e) {
      this.live--;
      c.close();
      throw e;
    }
  }

  private async acquire(): Promise<Conn> {
    while (this.idle.length) {
      const c = this.idle.pop() as Conn;
      if (!c.closed) return c;
      this.live--;
    }
    if (this.live < this.cfg.connections) return this.create();
    return new Promise<Conn>((res, rej) => this.waiters.push({ res, rej }));
  }

  private release(c: Conn, bad = false) {
    if (bad || c.closed) {
      c.close();
      this.live--;
      const w = this.waiters.shift();
      if (w) this.create().then(w.res, w.rej);
      return;
    }
    const w = this.waiters.shift();
    if (w) w.res(c);
    else this.idle.push(c);
  }

  async body(id: string): Promise<Buffer> {
    for (let attempt = 0; ; attempt++) {
      const c = await this.acquire();
      try {
        const b = await c.body(id);
        this.release(c);
        return b;
      } catch (e) {
        const protocolError = e instanceof NntpError;
        this.release(c, !protocolError);
        if (protocolError || attempt >= 1) throw e;
      }
    }
  }
}

export class Fetcher {
  private pools: NntpPool[];

  constructor(cfgs: NntpCfg[]) {
    this.pools = cfgs.map((c) => new NntpPool(c));
  }

  async body(id: string): Promise<Buffer> {
    const clean = id.replace(/[<>\s]/g, '');
    let last: unknown = new Error('No NNTP providers configured');
    for (const p of this.pools) {
      try {
        return await p.body(clean);
      } catch (e) {
        last = e;
      }
    }
    throw last;
  }
}

const fetchers = new Map<string, Fetcher>();

export function fetcherFor(cfgs: NntpCfg[]): Fetcher {
  const key = JSON.stringify(cfgs);
  let f = fetchers.get(key);
  if (!f) {
    f = new Fetcher(cfgs);
    fetchers.set(key, f);
    if (fetchers.size > 10) {
      const k = fetchers.keys().next().value;
      if (k) fetchers.delete(k);
    }
  }
  return f;
}

export async function testNntp(cfg: NntpCfg): Promise<void> {
  const c = new Conn(cfg);
  try {
    await c.open();
  } finally {
    c.close();
  }
}

export type Decoded = { data: Buffer; total: number; begin: number; end: number; name: string };

export function ydecode(raw: Buffer): Decoded {
  const out = Buffer.allocUnsafe(raw.length);
  let o = 0;
  let pos = 0;
  let total = 0;
  let begin = 0;
  let end = 0;
  let name = '';
  let inData = false;
  while (pos < raw.length) {
    let nl = raw.indexOf(10, pos);
    if (nl < 0) nl = raw.length;
    let lineEnd = nl;
    if (lineEnd > pos && raw[lineEnd - 1] === 13) lineEnd--;
    let s = pos;
    pos = nl + 1;
    if (lineEnd - s >= 2 && raw[s] === 0x2e && raw[s + 1] === 0x2e) s++;
    if (raw[s] === 0x3d && raw[s + 1] === 0x79) {
      const line = raw.toString('latin1', s, lineEnd);
      if (line.startsWith('=ybegin')) {
        total = Number(/size=(\d+)/.exec(line)?.[1] ?? 0);
        name = /name=(.*)$/.exec(line)?.[1]?.trim() ?? '';
        inData = true;
      } else if (line.startsWith('=ypart')) {
        begin = Number(/begin=(\d+)/.exec(line)?.[1] ?? 0);
        end = Number(/end=(\d+)/.exec(line)?.[1] ?? 0);
      } else if (line.startsWith('=yend')) {
        break;
      }
      continue;
    }
    if (!inData) continue;
    for (let i = s; i < lineEnd; i++) {
      let c = raw[i];
      if (c === 0x3d) {
        i++;
        c = (raw[i] - 64) & 255;
      }
      out[o++] = (c - 42) & 255;
    }
  }
  if (!begin) {
    begin = 1;
    end = total || o;
  }
  return { data: out.subarray(0, o), total, begin, end, name };
}
