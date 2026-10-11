#!/usr/bin/env node
// How other people's activity looks in real time (docs/REALTIME.md): an
// editor moves its pointer and drags a note along known paths; watchers, each
// in its own browser and over its own emulated link, record per frame where
// they draw the editor's cursor and the note. Watchers: a workspace member, a
// guest the board is shared with, and a visitor through the board's public link.
//
//   node parity/perf/realtime.mjs [--profiles lan,50,150,300] [--label base] [--out dir]
//                                 [--seconds 6] [--strip dir] [--roles member,guest,visitor]
//
// Needs a server (BOARDS_URL, default http://localhost:8911) with DEV_AUTH=1.
//
// The link: every client's live socket reaches the server through a TCP proxy of its own
// (`linkProxy`) that delays each chunk by half the profile's round trip plus
// random jitter, in order (a late chunk holds back those behind it, as TCP
// does), and stalls now and then for a burst (everything held, then let go at
// once: a Wi-Fi hiccup). Chrome's CDP network emulation (Network.emulateNetworkConditions)
// has a fixed latency but neither jitter nor bursts; the page itself loads directly.
//
// Measured per watcher and phase (cursor, drag, drop):
// - lag: the delay d that best fits the drawn path to the true one
//   (minimises the mean distance between drawn(t) and true(t - d));
// - err: the mean and p95 distance from the true path at that delay;
// - upd/s: frames a second in which the drawn position changed;
// - stall: of the frames in which the true path (at t - d) moved, the share in
//   which the drawn position didn't (frozen frames);
// - tele: teleports, frames in which the drawn position jumped more than
//   max(24 px, 3x the fastest the true path went within 150 ms, over the frame);
// - off: how far the drawn position strays off the path the true one took around then
//   (within 400 ms of t - d), p95 and max: an overshoot past a stop or a corner;
// - back: frames in which the drawn position went back against the true path's direction by
//   more than half a pixel (springing back);
// - jerk: the RMS of the second difference of the drawn position per frame
//   (px/frame²; the true path's own is given as `jerk0`);
// - after the drop: how far the note strays from where it lands (`drop.max`)
//   and when it last moves (`drop.settle`).
// And the editor's frame times (p50, p95, max), each client's WebSocket bytes
// a second in and out (CDP Network.webSocketFrame*).
import net from 'node:net';
import fs from 'node:fs';
import path from 'node:path';
import {launchBrowser} from '../lib/harness.mjs';

const args = process.argv.slice(2);
const opt = (name, dflt) => { const i = args.indexOf(`--${name}`); return i >= 0 ? args[i + 1] : dflt; };
const BASE = process.env.BOARDS_URL || 'http://localhost:8911';
const SERVER_PORT = +new URL(BASE).port;
const LABEL = opt('label', 'run');
const OUT = opt('out', 'target/realtime');
const SECONDS = +opt('seconds', 6);
const ROLES = opt('roles', 'member,guest,visitor').split(',');
const STRIP = opt('strip', null);
const PROFILES = {
  lan: {rtt: 0, jitter: 0, burstEvery: 0, burstMs: 0},
  50: {rtt: 50, jitter: 15, burstEvery: 0, burstMs: 0},
  150: {rtt: 150, jitter: 40, burstEvery: 3000, burstMs: 150},
  300: {rtt: 300, jitter: 80, burstEvery: 2000, burstMs: 300}
};
const profiles = opt('profiles', '50,150,300').split(',');
const RUN = Date.now().toString(36);
// Fresh users (and so a fresh workspace and board) for each profile.
let profileKey = '';
const email = name => `${name.toLowerCase()}-rt${RUN}${profileKey}@test.dev`;
const sleep = ms => new Promise(r => setTimeout(r, ms));

// ---------------------------------------------------------------------------
// The link

function linkProxy(profile, seed) {
  let s = seed;
  const rand = () => { s ^= s << 13; s ^= s >>> 17; s ^= s << 5; return (s >>> 0) / 4294967296; };
  const oneWay = profile.rtt / 2;
  const started = Date.now();
  // A burst: the link holds everything for burstMs, every burstEvery (each direction).
  const burstEnd = now => {
    if (!profile.burstEvery) return 0;
    const into = (now - started) % profile.burstEvery;
    return into < profile.burstMs ? now - into + profile.burstMs : 0;
  };
  const pipe = (from, to) => {
    let last = 0;
    from.on('data', chunk => {
      const now = Date.now();
      const due = Math.max(last, now + oneWay + rand() * profile.jitter, burstEnd(now));
      last = due;
      if (due <= now) to.write(chunk);
      else setTimeout(() => to.writable && to.write(chunk), due - now);
    });
    from.on('end', () => setTimeout(() => to.end(), Math.max(0, last - Date.now())));
    from.on('error', () => to.destroy());
  };
  const server = net.createServer(client => {
    client.setNoDelay(true);
    const upstream = net.connect(SERVER_PORT, '127.0.0.1');
    upstream.setNoDelay(true);
    pipe(client, upstream);
    pipe(upstream, client);
    upstream.on('close', () => client.destroy());
    client.on('close', () => upstream.destroy());
  });
  return new Promise(r => server.listen(0, '127.0.0.1', () => r({server, port: server.address().port})));
}

// ---------------------------------------------------------------------------
// Pages

// Records, every frame, where this page draws `name`'s cursor and note `id`
// (board units), and the frame's time (epoch ms, the same clock in every browser).
function recorder() {
  const rt = window.__rt = {samples: [], on: false, name: null, id: null, frames: []};
  const c = () => $CLJS.cljs.core;
  const kw = (n, ns) => c().keyword(ns, n);
  let lastFrame = 0;
  const frame = () => {
    const now = performance.now();
    if (rt.on) {
      const t = performance.timeOrigin + now;
      rt.frames.push(now - lastFrame);
      let cur = null;
      const el = rt.name && document.querySelector(`[data-collaborator="${rt.name}"]`);
      if (el) {
        const r = el.getBoundingClientRect();
        const m = el.parentNode.getScreenCTM().inverse();
        const p = new DOMPoint(r.left, r.top).matrixTransform(m);
        cur = [Math.round(p.x * 10) / 10, Math.round(p.y * 10) / 10, +getComputedStyle(el).opacity];
      }
      let obj = null, own = null;
      if (rt.id) {
        const db = c().deref($CLJS.uni.flow.app_db);
        const board = c().get(db, kw('selected-item-id', 'items.state.select'));
        const o = c().get_in(db, c().vector(kw('objects', 'board.object.state.transient'), board, c().uuid(rt.id)));
        const rect = o && c().get_in(o, c().vector(kw('data'), kw('rect')));
        if (rect) obj = [c().get(rect, kw('x')), c().get(rect, kw('y'))];
        const pos = c().get_in(db, c().vector(kw('local', 'board.multiplayer.state'), board, kw('pos')));
        if (pos) own = [c().get(pos, kw('x')), c().get(pos, kw('y'))];
      }
      rt.samples.push([t, cur, obj, own]);
    }
    lastFrame = now;
    requestAnimationFrame(frame);
  };
  requestAnimationFrame(frame);
}

async function client(name, port, {path: p = '/', anonymous = false} = {}) {
  const browser = await launchBrowser();
  const ctx = await browser.newContext({viewport: {width: 1300, height: 860}});
  await ctx.addInitScript(recorder);
  // The live socket (what presence travels on) goes through the emulated link; the page loads directly.
  await ctx.addInitScript(port => {
    const W = window.WebSocket;
    const L = function (url, protocols) { return new W(String(url).replace(/\/\/localhost:\d+/, `//localhost:${port}`), protocols); };
    L.prototype = W.prototype;
    Object.assign(L, {CONNECTING: 0, OPEN: 1, CLOSING: 2, CLOSED: 3});
    window.WebSocket = L;
  }, port);
  const page = await ctx.newPage();
  page.on('pageerror', e => console.log(`[${name}] pageerror:`, e.message));
  const cdp = await ctx.newCDPSession(page);
  await cdp.send('Network.enable');
  const bytes = {in: 0, out: 0, framesIn: 0, framesOut: 0};
  cdp.on('Network.webSocketFrameReceived', e => { bytes.in += e.response.payloadData.length; bytes.framesIn++; });
  cdp.on('Network.webSocketFrameSent', e => { bytes.out += e.response.payloadData.length; bytes.framesOut++; });
  const base = BASE;
  if (anonymous) await page.goto(base + p);
  else await page.goto(`${base}/auth/dev-login?email=${encodeURIComponent(email(name))}&name=${encodeURIComponent(name)}&next=${encodeURIComponent(p)}`);
  await page.waitForFunction(() => window.__boards?.connected(), null, {timeout: 60000});
  return {name, browser, ctx, page, bytes, base, cdp};
}

const api = (page, action, params = {}) => page.evaluate(async ([action, params]) => {
  const res = await fetch(`/api/${action}`, {method: 'POST', credentials: 'same-origin',
    headers: {'content-type': 'application/json'}, body: JSON.stringify({params})});
  const body = await res.json();
  if (!res.ok) throw new Error(`${action}: ${res.status} ${JSON.stringify(body)}`);
  return body;
}, [action, params]);

async function waitFor(fn, ms = 20000, what = 'condition') {
  const t0 = Date.now();
  for (;;) {
    const v = await fn();
    if (v) return v;
    if (Date.now() - t0 > ms) throw new Error(`timed out waiting for ${what}`);
    await sleep(100);
  }
}

// ---------------------------------------------------------------------------
// The paths (screen points of the editor's 1300x860 window)

// `--motion sine`: smooth loops that never stop. `--motion strokes` (the default): how a hand
// moves a mouse, in strokes: reaches with the minimum-jerk profile of human pointing (Flash &
// Hogan: x0 + (x1 - x0)(10τ³ - 15τ⁴ + 6τ⁵), at rest at both ends), pauses between them, and
// flicks that stop dead (at speed, then still). Stops are where a playback that guesses ahead
// overshoots and springs back.
const MOTION = opt('motion', 'strokes');
const minJerk = u => u * u * u * (10 - 15 * u + 6 * u * u);
// [dx, dy, ms, kind] from the previous point; kind: 'reach', 'flick' (constant speed, dead stop), 'hold'.
const STROKES = [[220, 0, 380, 'reach'], [0, 0, 250, 'hold'], [-60, 140, 300, 'reach'], [0, 0, 120, 'hold'],
  [-260, -40, 260, 'flick'], [0, 0, 400, 'hold'], [120, -150, 450, 'reach'], [40, 10, 180, 'reach'], [0, 0, 200, 'hold'],
  [-180, 60, 200, 'flick'], [0, 0, 300, 'hold'], [180, 80, 350, 'reach'], [0, 0, 500, 'hold']];
function strokes(t, scale = 1) {
  const total = STROKES.reduce((a, s) => a + s[2], 0);
  let ms = (t * 1000) % total, x = 0, y = 0;
  for (const [dx, dy, d, kind] of STROKES) {
    if (ms < d) {
      const f = kind === 'reach' ? minJerk(ms / d) : kind === 'flick' ? ms / d : 0;
      return {x: x + dx * scale * f, y: y + dy * scale * f};
    }
    ms -= d; x += dx * scale; y += dy * scale;
  }
  return {x, y};
}
// `--trace file`: the pointer replays a recorded human trace (SapiMouse or Balabit CSV, as
// src/test/bench/motion.cljs reads them), from `--trace-from` seconds in, fitted into the window.
const TRACE = opt('trace', null) && (() => {
  const lines = fs.readFileSync(opt('trace'), 'utf8').trim().split('\n');
  const balabit = lines[0].startsWith('record timestamp');
  const [ti, si, xi, yi] = balabit ? [1, 3, 4, 5] : [0, 2, 3, 4];
  const from = +opt('trace-from', 0) * 1000;
  let ev = lines.slice(1).map(l => l.split(',')).filter(c => c[si] === 'Move' || c[si] === 'Drag')
    .map(c => [(balabit ? 1000 : 1) * +c[ti], +c[xi], +c[yi]]).filter(e => e.every(Number.isFinite) && e[1] < 65000 && e[2] < 65000);
  const t0 = ev[0][0] + from;
  ev = ev.filter(e => e[0] >= t0).map(([t, x, y]) => [t - t0, x, y]);
  const xs = ev.map(e => e[1]), ys = ev.map(e => e[2]);
  const [x0, x1, y0, y1] = [Math.min(...xs), Math.max(...xs), Math.min(...ys), Math.max(...ys)];
  const k = Math.min(1, 1000 / Math.max(1, x1 - x0), 640 / Math.max(1, y1 - y0));
  return ev.map(([t, x, y]) => [t, 150 + (x - x0) * k, 120 + (y - y0) * k]);
})();
function traceAt(t) {
  const ms = t * 1000;
  let i = TRACE.findIndex(e => e[0] > ms);
  if (i < 0) i = TRACE.length;
  const [, x, y] = TRACE[Math.max(0, i - 1)];
  return {x, y};
}
const cursorPath = TRACE ? traceAt : MOTION === 'sine'
  ? t => ({x: 650 + 260 * Math.sin(t * 2 * Math.PI / 2.4), y: 470 + 170 * Math.sin(t * 2 * Math.PI / 1.6)})
  : t => { const p = strokes(t); return {x: 600 + p.x, y: 430 + p.y}; };
const dragPath = MOTION === 'sine'
  ? (start, t) => ({x: start.x + 300 * Math.sin(t * 2 * Math.PI / 3), y: start.y + 120 * (1 - Math.cos(t * 2 * Math.PI / 2))})
  : (start, t) => { const p = strokes(t, 0.9); return {x: start.x + p.x, y: start.y + p.y}; };

// Moves the editor's mouse along `fn` (seconds → screen point) at 60 events a
// second for `seconds`, through CDP without waiting for each event (awaiting
// page.mouse.move each time came to ~16 a second on a busy machine); `buttons`:
// 1 while dragging.
async function drive(c, fn, seconds, buttons = 0) {
  const t0 = Date.now();
  let n = 0;
  const move = p => c.cdp.send('Input.dispatchMouseEvent', {type: 'mouseMoved', x: p.x, y: p.y, buttons, button: buttons ? 'left' : 'none'});
  for (;;) {
    const t = (Date.now() - t0) / 1000;
    if (t > seconds) break;
    move(fn(t)).catch(() => {});
    n++;
    await sleep(Math.max(0, t0 + n * 1000 / 60 - Date.now()));
  }
  await move(fn(seconds));
}

// ---------------------------------------------------------------------------
// Metrics

const pct = (xs, q) => { if (!xs.length) return NaN; const s = [...xs].sort((a, b) => a - b); return s[Math.min(s.length - 1, Math.floor(q * s.length))]; };
const mean = xs => xs.reduce((a, b) => a + b, 0) / (xs.length || 1);
const dist = (a, b) => Math.hypot(a[0] - b[0], a[1] - b[1]);
const r1 = x => Math.round(x * 10) / 10;

function at(truth, t) {
  if (!truth.length || t < truth[0][0]) return null;
  let lo = 0, hi = truth.length - 1;
  if (t >= truth[hi][0]) return truth[hi][1];
  while (hi - lo > 1) { const mid = (lo + hi) >> 1; if (truth[mid][0] <= t) lo = mid; else hi = mid; }
  const [ta, a] = truth[lo], [tb, b] = truth[hi];
  const f = tb === ta ? 0 : (t - ta) / (tb - ta);
  return [a[0] + (b[0] - a[0]) * f, a[1] + (b[1] - a[1]) * f];
}

// The fastest the true path goes (px/ms) within 150 ms of `t` (over 50 ms steps:
// the true path is sampled at the editor's frames).
function fastest(truth, t) {
  let v = 0;
  for (let s = t - 150; s < t + 150; s += 25) {
    const a = at(truth, s - 25), b = at(truth, s + 25);
    if (a && b) v = Math.max(v, dist(a, b) / 50);
  }
  return v;
}

// How far `p` is from the true path between t - 400 and t + 400 ms (its polyline).
function offPath(truth, t, p) {
  let best = Infinity, prev = null;
  for (const [tt, q] of truth) {
    if (tt < t - 400) { prev = q; continue; }
    if (tt > t + 400) break;
    if (prev) {
      const dx = q[0] - prev[0], dy = q[1] - prev[1], l2 = dx * dx + dy * dy;
      const f = l2 ? Math.max(0, Math.min(1, ((p[0] - prev[0]) * dx + (p[1] - prev[1]) * dy) / l2)) : 0;
      best = Math.min(best, Math.hypot(p[0] - prev[0] - f * dx, p[1] - prev[1] - f * dy));
    } else best = Math.min(best, dist(p, q));
    prev = q;
  }
  return best === Infinity ? 0 : best;
}

// truth, drawn: [[t, [x, y]]]
function score(truth, drawn) {
  if (drawn.length < 10 || truth.length < 10) return null;
  let best = {d: 0, e: Infinity};
  for (let d = 0; d <= 1500; d += 5) {
    const es = [];
    for (const [t, p] of drawn) { const q = at(truth, t - d); if (q) es.push(dist(p, q)); }
    if (es.length < drawn.length * 0.5) continue;
    const e = mean(es);
    if (e < best.e) best = {d, e, es};
  }
  if (!best.es) return null;
  let stall = 0, moving = 0, tele = 0, changes = 0;
  const acc = [], acc0 = [];
  for (let i = 1; i < drawn.length; i++) {
    const [t0, a] = drawn[i - 1], [t1, b] = drawn[i];
    const q0 = at(truth, t0 - best.d), q1 = at(truth, t1 - best.d);
    const step = dist(a, b);
    if (step > 0.05) changes++;
    if (q0 && q1) {
      const tstep = dist(q0, q1);
      if (tstep > 0.5) { moving++; if (step < 0.05) stall++; }
      if (step > Math.max(24, 3 * fastest(truth, t1 - best.d) * Math.max(t1 - t0, 1000 / 60))) tele++;
      if (i >= 2) {
        const q00 = at(truth, drawn[i - 2][0] - best.d);
        if (q00) acc0.push(Math.hypot(q1[0] - 2 * q0[0] + q00[0], q1[1] - 2 * q0[1] + q00[1]));
      }
    }
    if (i >= 2) { const z = drawn[i - 2][1]; acc.push(Math.hypot(b[0] - 2 * a[0] + z[0], b[1] - 2 * a[1] + z[1])); }
  }
  const offs = [];
  let back = 0;
  for (let i = 0; i < drawn.length; i++) {
    const [t, p] = drawn[i];
    offs.push(offPath(truth, t - best.d, p));
    if (i > 0) {
      const a = drawn[i - 1][1], q0 = at(truth, drawn[i - 1][0] - best.d - 60), q1 = at(truth, t - best.d + 60);
      if (q0 && q1) {
        const dir = [q1[0] - q0[0], q1[1] - q0[1]], len = Math.hypot(...dir);
        if (len > 1 && ((p[0] - a[0]) * dir[0] + (p[1] - a[1]) * dir[1]) / len < -0.5) back++;
      }
    }
  }
  // Stops: still (within 1 px) for 100 ms after moving 40 px or more within 150 ms. How far the
  // drawn pointer goes past each, along the way it came, while the true one rests there (drawn
  // `lag` later), beyond the furthest the true one went itself in the 100 ms before (people
  // overshoot and come back too).
  const shoot = [];
  for (let i = 1; i < truth.length; i++) {
    const [t, p] = truth[i];
    let j = i + 1;
    while (j < truth.length && dist(truth[j][1], p) < 1) j++;
    const end = j < truth.length ? truth[j][0] : t + 1000;
    if (end - t < 100) continue;
    let b = i;
    while (b > 0 && truth[b][0] > t - 150) b--;
    const q = truth[b][1], d = dist(p, q);
    if (d < 40) continue;
    const u = [(p[0] - q[0]) / d, (p[1] - q[1]) / d];
    const proj = r => (r[0] - p[0]) * u[0] + (r[1] - p[1]) * u[1];
    const own = Math.max(0, ...truth.filter(([tt]) => tt >= t - 100 && tt <= end).map(([, r]) => proj(r)));
    const over = Math.max(0, ...drawn.filter(([tt]) => tt - best.d >= t && tt - best.d <= end).map(([, r]) => proj(r)));
    shoot.push(Math.max(0, over - own));
    i = j - 1;
  }
  const secs = (drawn[drawn.length - 1][0] - drawn[0][0]) / 1000;
  return {lag: best.d, stops: shoot.length, over95: r1(pct(shoot, 0.95)), overMax: r1(Math.max(0, ...shoot)),
          overShare: r1(100 * shoot.filter(x => x > 2).length / (shoot.length || 1)), err: r1(best.e), err95: r1(pct(best.es, 0.95)), ups: r1(changes / secs), stall: r1(100 * stall / (moving || 1)),
          off95: r1(pct(offs, 0.95)), off: r1(Math.max(0, ...offs)), back,
          tele, jerk: r1(Math.sqrt(mean(acc.map(a => a * a)))), jerk0: r1(Math.sqrt(mean(acc0.map(a => a * a)))), frames: drawn.length};
}

// After the drop (from the mouse-up on, the drawn path `lag` behind): jumps (more than
// max(24 px, 3x the fastest the true path went then, over the frame)); how far from where
// the note lands it is once the playback has reached the drop (`max`: a snap back, an
// overshoot); and when it last moves.
function dropScore(drawn, truth, landed, from, lag) {
  const out = drawn.filter(([t]) => t >= from);
  if (!out.length || !landed) return null;
  let max = 0, lastMove = from, tele = 0;
  for (let i = 0; i < out.length; i++) {
    const [t, p] = out[i];
    if (t >= from + lag + 100) max = Math.max(max, dist(p, landed));
    if (i) {
      const step = dist(p, out[i - 1][1]);
      if (step > 0.05) lastMove = t;
      if (step > Math.max(24, 3 * fastest(truth, t - lag) * Math.max(t - out[i - 1][0], 1000 / 60))) tele++;
    }
  }
  return {max: r1(max), settle: Math.round(lastMove - from), tele};
}

// ---------------------------------------------------------------------------

async function runProfile(key) {
  const profile = PROFILES[key];
  profileKey = key;
  const links = [];
  const link = async i => { const l = await linkProxy(profile, 0x1234567 + i * 7919); links.push(l.server); return l.port; };
  console.log(`\n== profile ${key}: rtt ${profile.rtt} ms, jitter ${profile.jitter} ms, bursts ${profile.burstMs} ms every ${profile.burstEvery} ms`);
  const editor = await client('Alice', await link(0));
  const {page} = editor;
  await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
  const workspaceId = await page.evaluate(() => window.__boards.workspaceId());
  const boardId = await page.evaluate(() => window.__boards.selectedId());
  // A note to drag, where the paths go.
  const {token} = await api(page, 'account.create-api-token', {name: 'rt'});
  const res = await fetch(`${BASE}/mcp`, {method: 'POST', headers: {'content-type': 'application/json', authorization: `Bearer ${token}`},
    body: JSON.stringify({jsonrpc: '2.0', id: 1, method: 'tools/call', params: {name: 'add_objects', arguments: {board_id: boardId, objects: [{type: 'sticky', x: 300, y: 250, text: 'Drag me'}]}}})});
  if (!res.ok) throw new Error(`mcp ${res.status}`);
  const note = await waitFor(async () => (await page.evaluate(() => window.__boards.objects())).find(o => o.text === 'Drag me'), 20000, 'the note');
  // The member, the guest and the visitor.
  const {['invite-url']: inviteUrl} = await api(page, 'workspace.invite', {'workspace-id': workspaceId, email: email('Bob')});
  await api(page, 'items.share', {'item-id': boardId, email: email('Gus'), role: 'viewer'});
  await api(page, 'items.set-public-access', {'item-id': boardId, access: 'view'});
  const boardUrl = new URL(await page.evaluate(() => window.__boards.selectedUrl()), BASE);
  // --roles member,guest,visitor (all by default): fewer watchers at once load the machine less.
  const make = {
    member: async () => client('Bob', await link(1), {path: new URL(inviteUrl).pathname}),
    guest: async () => client('Gus', await link(2), {path: `/?item=${boardId}`}),
    // A visitor opens the board's address without an account.
    visitor: async () => client('Visitor', await link(3), {path: boardUrl.pathname + boardUrl.search, anonymous: true})
  };
  const watchers = await Promise.all(ROLES.map(r => make[r]()));
  const roles = {Bob: 'member', Gus: 'guest', Visitor: 'visitor'};
  for (const w of watchers) {
    await waitFor(async () => (await w.page.evaluate(() => window.__boards.selectedId())) === boardId, 30000, `${w.name} on the board`);
    await w.page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await waitFor(async () => (await w.page.evaluate(() => window.__boards.objects())).some(o => o.id === note.id), 20000, `${w.name} has the note`);
  }
  // The note's screen place on the editor (board → screen through the canvas).
  const all = [editor, ...watchers];
  for (const c of all) await c.page.evaluate(([id]) => { window.__rt.name = 'Alice'; window.__rt.id = id; }, [note.id]);
  await page.mouse.move(650, 470);
  await waitFor(async () => (await watchers[0].page.locator('[data-collaborator="Alice"]').count()) > 0, 20000, 'Alice\'s cursor at Bob');
  await sleep(1500);

  const results = {};
  const take = async () => Object.fromEntries(await Promise.all(all.map(async c => [c.name, await c.page.evaluate(() => { const s = window.__rt.samples; const f = window.__rt.frames; window.__rt.samples = []; window.__rt.frames = []; return {s, f}; })])));
  const bytes0 = all.map(c => ({...c.bytes}));
  const tBytes = Date.now();
  const on = v => Promise.all(all.map(c => c.page.evaluate(v => { window.__rt.on = v; }, v)));

  // 1. The pointer alone, along a Lissajous curve.
  await on(true);
  await drive(editor, t => cursorPath(t), SECONDS);
  await sleep(1200);
  await on(false);
  const cur = await take();
  const truthCursor = cur.Alice.s.filter(s => s[3]).map(([t, , , own]) => [t, own]);

  // 2. Dragging the note (its body: the note is 250 wide from board 300,250).
  const box = await page.evaluate(([id]) => {
    const o = window.__boards.objects().find(o => o.id === id);
    return o.rect;
  }, [note.id]);
  // Find the screen point over the note's middle by moving the pointer and reading the local presence.
  const target = {x: box.x + box.width / 2, y: box.y + box.height / 2};
  let screen = {x: 400, y: 330};
  for (let i = 0; i < 6; i++) {
    await page.mouse.move(screen.x, screen.y);
    await sleep(120);
    const local = await page.evaluate(() => {
      const c = $CLJS.cljs.core, kw = (n, ns) => c.keyword(ns, n);
      const db = c.deref($CLJS.uni.flow.app_db);
      const board = c.get(db, kw('selected-item-id', 'items.state.select'));
      const p = c.get_in(db, c.vector(kw('local', 'board.multiplayer.state'), board, kw('pos')));
      return p && [c.get(p, kw('x')), c.get(p, kw('y'))];
    });
    if (!local) break;
    screen = {x: screen.x + (target.x - local[0]), y: screen.y + (target.y - local[1])};
    if (Math.abs(target.x - local[0]) < 1 && Math.abs(target.y - local[1]) < 1) break;
  }
  await page.mouse.move(screen.x, screen.y);
  console.log(`grab at screen ${Math.round(screen.x)},${Math.round(screen.y)} for board ${target.x},${target.y}`);
  await sleep(300);
  await on(true);
  await page.mouse.down();
  await drive(editor, t => dragPath(screen, t), SECONDS * 0.75, 1);
  const tUp = Date.now();
  // The playback delay each watcher came to while the drag went on, and the lateness it is from.
  const buffers = await Promise.all(watchers.map(w => w.page.evaluate(() => {
    const s = window.__boards.smoothing?.(); const c = s && Object.values(s)[0];
    if (!c) return null;
    const x = c.excess || [], q = p => x.length ? Math.round(x[Math.min(x.length - 1, Math.floor(p * x.length))]) : null;
    return {delay: Math.round(c.delay), gap: Math.round(c.gap), late50: q(.5), late90: q(.9)};
  })));
  await page.mouse.up();
  await sleep(2500);
  await on(false);
  const drag = await take();
  const truthObj = drag.Alice.s.filter(s => s[2]).map(([t, , obj]) => [t, obj]);
  if (!truthObj.length || dist(truthObj[0][1], truthObj[truthObj.length - 1][1]) < 1) { console.log("the note did not move"); await page.screenshot({path: path.join(OUT, `nodrag-${key}.png`)}); }
  const landed = truthObj.length ? truthObj[truthObj.length - 1][1] : null;
  const secs = (Date.now() - tBytes) / 1000;

  const editorFrames = [...cur.Alice.f, ...drag.Alice.f].filter(x => x > 0 && x < 1000);
  results.editor = {frameP50: r1(pct(editorFrames, 0.5)), frameP95: r1(pct(editorFrames, 0.95)), frameMax: r1(Math.max(...editorFrames)),
                    outBps: Math.round((editor.bytes.out - bytes0[0].out) / secs), framesOutPerSec: r1((editor.bytes.framesOut - bytes0[0].framesOut) / secs), inBps: Math.round((editor.bytes.in - bytes0[0].in) / secs)};
  for (const [i, w] of watchers.entries()) {
    const drawnCursor = cur[w.name].s.filter(s => s[1] && s[1][2] > 0.5).map(([t, c]) => [t, [c[0], c[1]]]);
    const drawnObj = drag[w.name].s.filter(s => s[2]).map(([t, , o]) => [t, o]);
    const during = drawnObj.filter(([t]) => t <= tUp + 200);
    results[w.name] = {role: roles[w.name],
      cursor: score(truthCursor, drawnCursor),
      drag: score(truthObj.filter(([t]) => t <= tUp), during),
      drop: dropScore(drawnObj, truthObj, landed, tUp, (score(truthObj.filter(([t]) => t <= tUp), during) || {lag: 0}).lag),
      inBps: Math.round((w.bytes.in - bytes0[i + 1].in) / secs), outBps: Math.round((w.bytes.out - bytes0[i + 1].out) / secs),
      framesInPerSec: r1((w.bytes.framesIn - bytes0[i + 1].framesIn) / secs),
      // The playback delay (jitter buffer) each watcher came to, when it has one.
      buffer: buffers[i]};
    if (STRIP) {
      fs.mkdirSync(STRIP, {recursive: true});
      const file = path.join(STRIP, `${LABEL}-${key}-${w.name}.json`);
      fs.writeFileSync(file, JSON.stringify({truthCursor, drawnCursor, truthObj, drawnObj, tUp}));
    }
  }
  for (const c of all) await c.browser.close();
  for (const l of links) l.close();
  return results;
}

// --rescore <strip dir>: the measures again from the frames a run kept (--strip), e.g.
// after a change of how they are measured.
if (args.includes('--rescore')) {
  const dir = opt('rescore');
  for (const f of fs.readdirSync(dir).filter(f => f.startsWith(`${LABEL}-`)).sort()) {
    const d = JSON.parse(fs.readFileSync(path.join(dir, f)));
    const truthObj = d.truthObj.filter(([t]) => t <= d.tUp);
    const s = (x) => x ? `lag ${x.lag} err ${x.err}/${x.err95} upd/s ${x.ups} stall ${x.stall}% overshoot ${x.over95}/${x.overMax} (${x.overShare}% of ${x.stops} stops) off ${x.off95}/${x.off} back ${x.back} tele ${x.tele} jerk ${x.jerk} (${x.jerk0})` : 'n/a';
    const landed = d.truthObj.length ? d.truthObj[d.truthObj.length - 1][1] : null;
    const drop = dropScore(d.drawnObj, d.truthObj, landed, d.tUp, (score(truthObj, d.drawnObj.filter(([t]) => t <= d.tUp + 200)) || {lag: 0}).lag);
    console.log(f.replace('.json', '').padEnd(24), `cursor: ${s(score(d.truthCursor, d.drawnCursor))}`);
    console.log(''.padEnd(24), `drag:   ${s(score(truthObj, d.drawnObj.filter(([t]) => t <= d.tUp + 200)))}`);
    console.log(''.padEnd(24), `drop:   ${drop ? `max ${drop.max} settle ${drop.settle} ms tele ${drop.tele}` : 'n/a'}`);
  }
  process.exit(0);
}

const out = {label: LABEL, at: new Date().toISOString(), base: BASE, profiles: {}};
for (const key of profiles) {
  out.profiles[key] = await runProfile(key);
  const r = out.profiles[key];
  console.log(`editor: frames p50 ${r.editor.frameP50} p95 ${r.editor.frameP95} max ${r.editor.frameMax} ms; out ${r.editor.outBps} B/s (${r.editor.framesOutPerSec} frames/s), in ${r.editor.inBps} B/s`);
  for (const [name, w] of Object.entries(r)) {
    if (name === 'editor') continue;
    const f = s => s ? `lag ${s.lag} err ${s.err}/${s.err95} upd/s ${s.ups} stall ${s.stall}% overshoot ${s.over95}/${s.overMax} (${s.overShare}% of ${s.stops} stops) off ${s.off95}/${s.off} back ${s.back} tele ${s.tele} jerk ${s.jerk} (${s.jerk0})` : 'n/a';
    console.log(`${w.role.padEnd(8)} cursor: ${f(w.cursor)}`);
    console.log(`${''.padEnd(8)} drag:   ${f(w.drag)}`);
    console.log(`${''.padEnd(8)} drop:   ${w.drop ? `max ${w.drop.max} settle ${w.drop.settle} ms tele ${w.drop.tele}` : 'n/a'}; in ${w.inBps} B/s (${w.framesInPerSec} frames/s), out ${w.outBps} B/s; buffer ${w.buffer ? `${w.buffer.delay} ms (gap ${w.buffer.gap}, late p50 ${w.buffer.late50} p90 ${w.buffer.late90})` : 'none'}`);
  }
}
fs.mkdirSync(OUT, {recursive: true});
const file = path.join(OUT, `${LABEL}-${Date.now()}.json`);
fs.writeFileSync(file, JSON.stringify(out, null, 1));
console.log(`\nwrote ${file}`);
process.exit(0);
