// Shared pieces of the load generator (perf/load.mjs): HTTP calls as a signed-in
// user, the sticky-note template, latency histograms.
import {readFileSync} from 'node:fs';
import {randomUUID} from 'node:crypto';
import http from 'node:http';
import {gunzipSync} from 'node:zlib';

export const now = () => performance.timeOrigin + performance.now();

// One keep-alive agent per process: thousands of users share a few sockets.
export const agent = new http.Agent({keepAlive: true, maxSockets: 64});

// A plain HTTP request; answers {status, headers, body (string), bytes}.
export function request(base, path, {method = 'GET', headers = {}, body} = {}) {
  return new Promise((resolve, reject) => {
    const url = new URL(path, base);
    const req = http.request(url, {method, headers, agent}, res => {
      const chunks = [];
      res.on('data', c => chunks.push(c));
      res.on('end', () => {
        const buf = Buffer.concat(chunks);
        // Like a browser: gzip accepted, and undone here (bytes are what came over the wire).
        const body = res.headers['content-encoding'] === 'gzip' ? gunzipSync(buf) : buf;
        resolve({status: res.statusCode, headers: res.headers, body: body.toString('utf8'), bytes: buf.length});
      });
      res.on('error', reject);
    });
    req.on('error', reject);
    req.setTimeout(120000, () => req.destroy(new Error(`timeout ${path}`)));
    if (body) req.write(body);
    req.end();
  });
}

// Signs in as `email` through /auth/dev-login (DEV_AUTH=1): answers the
// session cookie ("boards_session=…").
export async function devLogin(base, email, name = email) {
  const res = await request(base, `/auth/dev-login?email=${encodeURIComponent(email)}&name=${encodeURIComponent(name)}&next=/`);
  const set = [res.headers['set-cookie']].flat().find(c => c?.startsWith('boards_session='));
  if (!set) throw new Error(`dev-login ${email}: ${res.status} ${res.body.slice(0, 200)}`);
  return set.split(';')[0];
}

// POST /api/<action> as the user with `cookie`; answers {json, bytes}.
export async function api(base, cookie, action, params = {}, {raw = false} = {}) {
  const res = await request(base, `/api/${action}`, {
    method: 'POST',
    headers: {cookie, 'content-type': 'application/json', 'accept-encoding': 'gzip, deflate, br'},
    body: JSON.stringify({params}),
  });
  if (res.status !== 200) throw new Error(`${action}: ${res.status} ${res.body.slice(0, 300)}`);
  return raw ? res : JSON.parse(res.body);
}

// ---------------------------------------------------------------------------
// Items as the client writes them (items.sync.wire/item->wire).

const STICKY = readFileSync(new URL('./fixtures/sticky.transit', import.meta.url), 'utf8').trim();

// A sticky note's transit data at (x, y) with `text`; `mark` (if any) is a
// trailing key the load generator reads latencies from (a new keyword at
// the end of the map, so the transit cache codes before it still hold).
export function stickyData(x, y, text, mark) {
  let s = STICKY.replaceAll('"Idea"', JSON.stringify(text));
  // The item's rect is the last {:x :y} of the map.
  const i = s.lastIndexOf('"~:x",300,"~:y",300]');
  s = s.slice(0, i) + `"~:x",${Math.round(x)},"~:y",${Math.round(y)}]` + s.slice(i + '"~:x",300,"~:y",300]'.length);
  if (mark) s = s.slice(0, -1) + `,"~:perf","${mark}"]`;
  return s;
}

export function sticky(boardId, {id = randomUUID(), x = 0, y = 0, text = 'Idea', mark} = {}) {
  return {'item-id': id, 'parent-id': boardId, 'item-type': 'object', data: stickyData(x, y, text, mark), title: '', deleted: false};
}

export function board(parentId, title, id = randomUUID()) {
  return {'item-id': id, 'parent-id': parentId, 'item-type': 'file',
    data: `["^ ","~:title",${JSON.stringify(title)},"~:file-type","~:board","~:order",[1]]`, title, deleted: false};
}

// Latency marks: "<kind>|<sender>|<seq>|<sent at, ms>".
export const MARK_RE = /"~:perf\\",\\"([ep])\|(\d+)\|(\d+)\|([\d.]+)\\"/g;
export const PRESENCE_RE = /"t":([\d.]+)/;

// ---------------------------------------------------------------------------
// Histograms: log buckets 1% wide from 0.01ms; mergeable across processes.

const G = Math.log(1.01);
export class Hist {
  constructor(counts = {}) { this.counts = counts; this.n = 0; for (const c of Object.values(counts)) this.n += c; }
  add(ms) {
    const b = ms <= 0.01 ? 0 : Math.ceil(Math.log(ms / 0.01) / G);
    this.counts[b] = (this.counts[b] || 0) + 1;
    this.n++;
  }
  merge(other) { for (const [b, c] of Object.entries(other.counts)) { this.counts[b] = (this.counts[b] || 0) + c; this.n += c; } return this; }
  q(p) {
    if (!this.n) return null;
    const target = Math.ceil(p * this.n);
    let seen = 0;
    for (const b of Object.keys(this.counts).map(Number).sort((a, b) => a - b)) {
      seen += this.counts[b];
      if (seen >= target) return +(0.01 * Math.pow(1.01, b)).toFixed(2);
    }
    return null;
  }
  summary() { return {n: this.n, p50: this.q(0.5), p95: this.q(0.95), p99: this.q(0.99), max: this.q(1)}; }
}

export const median = xs => { const s = [...xs].sort((a, b) => a - b); return s.length ? s[Math.floor((s.length - 1) / 2)] : null; };
export const pct = (xs, p) => { const s = [...xs].sort((a, b) => a - b); return s.length ? s[Math.min(s.length - 1, Math.ceil(p * s.length) - 1)] : null; };

export const sleep = ms => new Promise(r => setTimeout(r, ms));

// Runs `fn` over `xs` with at most `n` at a time.
export async function pool(xs, n, fn) {
  const out = new Array(xs.length);
  let i = 0;
  await Promise.all(Array.from({length: Math.min(n, xs.length)}, async () => {
    while (i < xs.length) { const k = i++; out[k] = await fn(xs[k], k); }
  }));
  return out;
}
