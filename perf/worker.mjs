// A load-generator worker (forked by perf/load.mjs): runs a share of the
// clients, each speaking the app's live sync protocol like the client does
// (items.realtime.state):
//
// - load: items.sync from 0 (a member) or items.sync-shared (a link guest);
// - the socket /api/events.sub, and on open items.sync since its stag again
//   (a guest: items.sync-shared again), and the same on every `resync`;
// - editors write {"type":"write","items":[…]} and send presence (pointer,
//   view, selection, and :moving while dragging) at the client's rate;
// - with rooms (--rooms 1, rooms per board): says its board is open
//   ({"type":"rooms"}), and catches up as the client does (on `changed` of
//   its board, `opened` after a `changed`, `resync` from its `since`).
//
// Tracking clients keep the items they have (by stag) to check convergence;
// the others read only what they need (the latency marks) from the frames.
import WebSocket from 'ws';
import {randomBytes, randomUUID} from 'node:crypto';
import net from 'node:net';
import {monitorEventLoopDelay} from 'node:perf_hooks';
import {api, Hist, MARK_RE, now, request, sticky, sleep} from './lib.mjs';

let cfg;
const clients = [];
const stats = {
  msgsIn: 0, bytesIn: 0, msgsOut: 0, bytesOut: 0, loadBytes: 0,
  writes: 0, writeItems: 0, acked: 0, errors: 0, resyncs: 0, syncs: 0, syncBytes: 0, closes: 0, reconnects: 0, connectFailures: 0,
  marksSeen: 0, presenceSeen: 0, presenceFrames: 0, snapshotBytes: 0,
};
let hist = newHists();
function newHists() {
  return {itemsToEditor: new Hist(), itemsToViewer: new Hist(), presenceToEditor: new Hist(), presenceToViewer: new Hist(), ack: new Hist()};
}
const setup = [];   // {total, load, socket, bytes}
const snapshotUrls = new Set();   // the snapshots first loads named (a CDN would fetch each once)
let running = false;
let runCpu, runStarted, loopDelay, runStats = {};

// A masked WebSocket text frame with `text`.
function wsFrame(text) {
  const payload = Buffer.from(text);
  const n = payload.length;
  const head = n < 126 ? Buffer.from([0x81, 0x80 | n]) : Buffer.from([0x81, 0x80 | 126, n >> 8, n & 255]);
  const mask = randomBytes(4);
  for (let i = 0; i < n; i++) payload[i] ^= mask[i & 3];
  return Buffer.concat([head, mask, payload]);
}

const fnv = s => { let h = 0x811c9dc5; for (let i = 0; i < s.length; i++) { h ^= s.charCodeAt(i); h = Math.imul(h, 16777619); } return (h >>> 0).toString(16); };

class Client {
  constructor(spec) {
    Object.assign(this, spec);   // {kind, idx, cookie, track, measure, base, board}
    this.base ||= cfg.base;
    this.board ||= cfg.boardId;
    this.stag = 0;
    // Rooms per board: the highest stag heard in the board's room, and the
    // lowest of changes told of and not read yet.
    this.roomStag = 0;
    this.behind = null;
    this.items = this.track ? new Map() : null;
    this.pending = [];   // send times of writes awaiting `written`
    this.seq = 0;
    this.mine = [];
    this.senders = new Map();  // presence: connection → its sender ("s")
    this.pos ={x: Math.random() * 4000, y: Math.random() * 3000};
  }

  get editor() { return this.kind === 'editor'; }
  get objectIds() { return cfg.objectsByBoard?.[this.board] ?? cfg.objectIds; }

  // Reads what changed since it last heard (from `since` at the latest), as the client does.
  catchUp(since) {
    let from = this.stag;
    if (this.roomStag) from = Math.min(from, this.roomStag);
    if (this.behind != null) from = Math.min(from, this.behind - 1);
    if (typeof since === 'number') from = Math.min(from, since);
    this.behind = null;
    return this.fetchSync(Math.max(0, from));
  }

  // What the client loads: the workspace's items (member) or the shared board's (guest).
  async fetchSync(since = this.stag) {
    const shared = cfg.mode === 'link' && !this.editor;
    // A first load comes as a snapshot (a URL, signed; then fetched, as a CDN would serve it), as the client asks.
    const snapshot = cfg.snapshots && since === 0;
    const res = shared
      ? await api(this.base, this.cookie, 'items.sync-shared', cfg.guestSince ? {'item-id': this.board, since, 'snapshot?': snapshot} : {'item-id': this.board}, {raw: true})
      : await api(this.base, this.cookie, 'items.sync', {'workspace-id': cfg.workspaceId, since, 'snapshot?': snapshot}, {raw: true});
    stats.syncs++;
    stats.syncBytes += res.bytes;
    let bytes = res.bytes;
    let body = res.body;
    const m = snapshot && /"snapshot":"([^"]+)"/.exec(body);
    if (m) {
      const snap = await request(this.base, m[1], {headers: {'accept-encoding': 'gzip'}});
      if (snap.status !== 200) throw new Error(`snapshot: ${snap.status}`);
      bytes += snap.bytes;
      stats.snapshotBytes += snap.bytes;
      snapshotUrls.add(m[1]);
      // The snapshot's items, then the answer's own.
      const {items, ...rest} = JSON.parse(body);
      // (Items first: the stag stays last, where light clients read it.)
      body = JSON.stringify({items: JSON.parse(snap.body).items.concat(items), ...rest});
    }
    this.absorb(body);
    return bytes;
  }

  absorb(body) {
    let stag = null;
    if (this.track) {
      const j = JSON.parse(body);
      if (typeof j.stag === 'number') stag = j.stag;
      for (const it of j.items) this.apply(it);
    } else {
      const m = body.match(/"stag":(\d+)\}$/);
      if (m) stag = +m[1];
    }
    // All up to it is read (its board's too).
    if (stag != null) {
      this.stag = Math.max(this.stag, stag);
      if (this.roomStag) this.roomStag = Math.max(this.roomStag, stag);
    }
  }

  apply(it) {
    const have = this.items.get(it['item-id']);
    if (!have || have.stag < it.stag) this.items.set(it['item-id'], {stag: it.stag, data: it.data, deleted: !!it.deleted, parent: it['parent-id']});
  }

  async connect() {
    const t0 = now();
    const loadBytes = await this.fetchSync();
    const t1 = now();
    stats.loadBytes += loadBytes;
    const q = (cfg.rooms ? 'rooms=1&' : '') + (cfg.mode === 'link' && !this.editor ? `item-id=${this.board}` : `workspace-id=${cfg.workspaceId}`);
    if (!this.measure) {
      await this.connectSink(q);
      setup.push({total: now() - t0, load: t1 - t0, socket: now() - t1, bytes: loadBytes});
      return;
    }
    await this.openSocket(q);
    const t2 = now();
    setup.push({total: t2 - t0, load: t1 - t0, socket: t2 - t1, bytes: loadBytes});
  }

  // The socket; when it closes unasked, it opens again a second later, as
  // the client does: catching up from its stag, and writing again what was
  // not acknowledged (writes are idempotent upserts).
  openSocket(q) {
    return new Promise((resolve, reject) => {
      const ws = new WebSocket(`${this.base.replace('http', 'ws')}/api/events.sub?${q}`, {headers: {cookie: this.cookie}, perMessageDeflate: false});
      this.ws = ws;
      let opened = false;
      ws.on('message', (data, isBinary) => {
        // A viewer that doesn't measure reads only the frame's start (type
        // and stag): decoding every frame of thousands of viewers would make
        // the load generator the bottleneck.
        if (!this.measure && data.length > 200) {
          const head = data.toString('latin1', 0, 48);
          if (head.startsWith('{"type":"presences"') || head.startsWith('{"type":"items"')) {
            stats.msgsIn++;
            stats.bytesIn += data.length;
            const m = /^\{"type":"items","stag":(\d+)/.exec(head);
            if (m) this.heard(+m[1], data.toString('latin1', data.length - 64).includes('"board-id"'));
            return;
          }
        }
        this.onMessage(data.toString(), resolve);
      });
      ws.on('open', () => {
        opened = true;
        // The client catches up on what it missed while connecting.
        this.catchUp().catch(() => {});
        if (this.pending.length) {
          const again = this.pending.flatMap(p => p.items);
          this.pending = [];
          this.write(again);
        }
      });
      ws.on('error', e => { if (!opened) reject(e); });
      ws.on('close', () => {
        if (this.closing) { this.closed = true; resolve(); return; }
        if (opened) stats.closes++;
        resolve();
        setTimeout(() => {
          if (this.closing) return;
          stats.reconnects++;
          this.openSocket(q).catch(() => { this.closed = true; });
        }, 1000);
      });
    });
  }

  // A viewer that doesn't measure: the real upgrade on a plain TCP socket,
  // then only counts what arrives (no frame parsing: with thousands of them
  // the load generator would otherwise be the bottleneck). It catches up
  // once on open, like the client; it can't act on a `resync` (none happen
  // in these runs: see the measuring clients' counts).
  connectSink(q) {
    const url = new URL(this.base);
    return new Promise((resolve, reject) => {
      const sock = net.connect(+url.port, url.hostname);
      this.sink = sock;
      let open = false;
      sock.on('connect', () => {
        sock.write(`GET /api/events.sub?${q} HTTP/1.1\r\nHost: ${url.host}\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n` +
          `Sec-WebSocket-Key: ${randomBytes(16).toString('base64')}\r\nSec-WebSocket-Version: 13\r\nCookie: ${this.cookie}\r\n\r\n`);
      });
      sock.on('data', buf => {
        stats.bytesIn += buf.length;
        if (!open) {
          const head = buf.toString('latin1', 0, 64);
          if (!head.startsWith('HTTP/1.1 101')) { sock.destroy(); reject(new Error(head.split('\r\n')[0])); return; }
          open = true;
          this.catchUp().catch(() => {});
          if (cfg.rooms) this.send({type: 'rooms', 'board-ids': [this.board]});
          // Its board and view, as the client says when it opens a board.
          if (cfg.viewerPresenceHz) this.presence();
          resolve();
        }
      });
      sock.on('error', e => { if (!open) reject(e); });
      sock.on('close', () => { if (open && !this.closing) stats.closes++; this.closed = true; });
    });
  }

  send(obj) {
    const s = JSON.stringify(obj);
    if (this.sink) {
      // A viewer that only counts: the frame by hand (masked, as a client's are).
      if (this.closed) return;
      this.sink.write(wsFrame(s));
    } else {
      if (this.ws?.readyState !== 1) return;
      this.ws.send(s);
    }
    stats.msgsOut++;
    stats.bytesOut += s.length;
  }

  onMessage(text, onHello) {
    stats.msgsIn++;
    stats.bytesIn += text.length;
    const t = now();
    if (text.startsWith('{"type":"items"')) {
      const m = /^\{"type":"items","stag":(\d+)/.exec(text);
      if (m) this.heard(+m[1], text.slice(-64).includes('"board-id"'));
      if (running) {
        for (const mk of text.matchAll(MARK_RE)) {
          if (this.editor && +mk[2] === this.idx) continue;   // our own write coming back
          stats.marksSeen++;
          (this.editor ? hist.itemsToEditor : hist.itemsToViewer).add(t - +mk[4]);
        }
      }
      if (this.track) {
        const j = JSON.parse(text);
        for (const it of j.items) this.apply(it);
      }
      return;
    }
    if (text.startsWith('{"type":"presence"') || text.startsWith('{"type":"presences"')) {
      if (running) {
        stats.presenceFrames++;
        // Each presence state has its sender ("s") and when it was sent ("t"),
        // in either order: they come in pairs — or, in a delta (only the
        // changed fields), "t" alone: the sender is the one its connection
        // last said. (Our own is skipped.)
        let s = null, sent = null, conn = null;
        for (const m of text.matchAll(/"connection":"([0-9a-f-]{36})"|"s":(\d+)|"t":([\d.]+)/g)) {
          if (m[1] !== undefined) { conn = m[1]; s = sent = null; continue; }
          if (m[2] !== undefined) { s = +m[2]; if (conn) this.senders.set(conn, s); } else sent = +m[3];
          if (s === null && sent !== null && conn) s = this.senders.get(conn) ?? null;
          if (s === null || sent === null) continue;
          if (!(this.editor && s === this.idx)) {
            stats.presenceSeen++;
            (this.editor ? hist.presenceToEditor : hist.presenceToViewer).add(t - sent);
          }
          s = sent = null;
        }
      }
      return;
    }
    const msg = JSON.parse(text);
    switch (msg.type) {
      case 'hello':
        this.connection = msg.connection;
        this.lastPresence = null;
        if (cfg.rooms) this.send({type: 'rooms', 'board-ids': [this.board]});
        onHello();
        break;
      // Rooms per board (as items.realtime.state).
      case 'changed':
        this.behind = this.behind == null ? msg.stag : Math.min(this.behind, msg.stag);
        if (msg['board-ids'].includes(this.board)) this.catchUp().catch(() => {});
        break;
      case 'opened':
        if (!this.roomStag && msg.at?.[this.board] != null) this.roomStag = msg.at[this.board];
        if (this.behind != null) this.catchUp().catch(() => {});
        break;
      case 'written': {
        const sent = this.pending.shift();
        if (sent !== undefined) { stats.acked++; if (running) hist.ack.add(t - sent.t); }
        break;
      }
      case 'error':
        this.pending.shift();
        stats.errors++;
        if (stats.errors < 5) console.error(`[worker] ${this.kind}${this.idx} error:`, msg.message);
        break;
      case 'resync':
        stats.resyncs++;
        this.catchUp(msg.since).catch(() => {});
        break;
    }
  }

  // An `items` frame at `stag` was heard: in its board's room, or the rest.
  heard(stag, inRoom) {
    if (inRoom) this.roomStag = Math.max(this.roomStag, stag);
    else this.stag = Math.max(this.stag, stag);
  }

  // ---- what an editor does

  mark() { return `e|${this.idx}|${++this.seq}|${now().toFixed(2)}`; }

  // With cfg.diffs, a write to an object the server has is a diff of its data (what the web client
  // sends: server/src/diff.rs): the mark and the position, as the object's data map changes.
  asDiffs(items) {
    return items.map(it => {
      if (it.deleted || !this.known.has(it['item-id'])) { this.known.add(it['item-id']); return it; }
      const mark = /"~:perf","([^"]*)"/.exec(it.data)?.[1];
      const rect = /"~:x",(-?\d+),"~:y",(-?\d+)\]$/.exec(it.data.replace(/,"~:perf","[^"]*"\]$/, ']'));
      const ow = ['^ ', ...(mark ? ['~:perf', mark] : []), ...(rect ? ['~:moved', ['^ ', '~:x', +rect[1], '~:y', +rect[2]]] : [])];
      return {'item-id': it['item-id'], 'parent-id': it['parent-id'], 'item-type': it['item-type'], title: '', deleted: false,
        diff: JSON.stringify(['^ ', '~:ow', ow]), base: 0};
    });
  }

  write(items) {
    if (cfg.diffs) {
      this.known ??= new Set(cfg.objectIds);
      items = this.asDiffs(items);
    }
    this.pending.push({t: now(), items});
    stats.writes++;
    stats.writeItems += items.length;
    this.send({type: 'write', items});
  }

  presence(extra = {}) {
    this.pos.x += (Math.random() - 0.5) * 40;
    this.pos.y += (Math.random() - 0.5) * 40;
    const state = {
      pos: {x: Math.round(this.pos.x), y: Math.round(this.pos.y)},
      selection: this.selection || [],
      name: `${this.kind} ${this.idx}`,
      view: {x: Math.round(this.pos.x - 700), y: Math.round(this.pos.y - 400), width: 1400, height: 800},
      ...extra, t: +now().toFixed(2), s: this.idx};
    // --presence-delta 1: after the first, only what changed (a field gone: null), as the web client.
    const last = cfg.presenceDelta && this.lastPresence;
    if (last) {
      const delta = {};
      for (const k of Object.keys(last)) if (!(k in state)) delta[k] = null;
      for (const [k, v] of Object.entries(state)) if (JSON.stringify(v) !== JSON.stringify(last[k])) delta[k] = v;
      this.send({type: 'presence', delta});
    } else {
      this.send({type: 'presence', 'board-id': this.board, state});
    }
    this.lastPresence = state;
  }

  pick() {
    const ids = this.mine.length && Math.random() < 0.5 ? this.mine : this.objectIds;
    return ids[Math.floor(Math.random() * ids.length)];
  }

  async act() {
    const r = Math.random();
    if (r < 0.5 && this.objectIds.length) {
      {
        // Drag an object: :moving in the presence while dragging, then the write.
        const id = this.pick();
        this.selection = [id];
        const origin = {x: Math.round(this.pos.x), y: Math.round(this.pos.y)};
        const steps = 6;
        for (let i = 1; i <= steps && running; i++) {
          this.dragDelta = {x: i * 15, y: i * 10};
          await sleep(100);
        }
        this.dragDelta = null;
        this.write([sticky(this.board, {id, x: origin.x + 90, y: origin.y + 60, text: 'Moved', mark: this.mark()})]);
        return;
      }
    }
    if (r < 0.8) {
      // Type into a sticky: the client writes about every 100ms while typing.
      const id = this.pick();
      this.selection = [id];
      let text = '';
      for (let i = 0; i < 4 && running; i++) {
        text += 'word ';
        this.write([sticky(this.board, {id, x: this.pos.x, y: this.pos.y, text, mark: this.mark()})]);
        await sleep(150);
      }
      return;
    }
    // Now and then, paste a few stickies (one write of ~13 KB: past what a
    // Postgres notification carries, for the multi-process mode).
    if (r > 0.97) {
      const pasted = Array.from({length: 8}, (_, k) => sticky(this.board, {x: this.pos.x + k * 260, y: this.pos.y, text: 'Pasted', mark: this.mark()}));
      this.mine.push(...pasted.map(p => p['item-id']));
      this.write(pasted);
      return;
    }
    // Add a sticky.
    const id = randomUUID();
    this.mine.push(id);
    this.selection = [id];
    this.write([sticky(this.board, {id, x: this.pos.x, y: this.pos.y, text: 'New', mark: this.mark()})]);
  }

  async editLoop() {
    while (running) {
      await sleep(-Math.log(1 - Math.random()) * cfg.editIntervalMs);
      if (!running) break;
      await this.act();
    }
  }

  presenceLoop(hz) {
    if (!hz) return;
    const tick = () => {
      if (!running) return;
      this.presence(this.dragDelta ? {moving: {ids: this.selection, origin: this.pos, delta: this.dragDelta}} : {});
      this.presenceTimer = setTimeout(tick, 1000 / hz * (0.8 + Math.random() * 0.4));
    };
    this.presenceTimer = setTimeout(tick, Math.random() * 1000 / hz);
  }

  digest() {
    const out = {};
    for (const [id, it] of this.items) if (it.parent === this.board || id === this.board) out[id] = `${it.stag}:${it.deleted ? 'd' : ''}${fnv(it.data)}`;
    return out;
  }
}

process.on('message', async msg => {
  try {
    if (msg.cmd === 'init') {
      cfg = msg.cfg;
      for (const spec of msg.clients) clients.push(new Client(spec));
      process.send({type: 'ready'});
    } else if (msg.cmd === 'connect') {
      // Connect at `rate` per second (this worker's share), `concurrency` at a time.
      const {rate, concurrency} = msg;
      const gap = rate ? 1000 / rate : 0;
      let inflight = 0;
      const all = [];
      for (const c of clients) {
        while (inflight >= concurrency) await sleep(5);
        inflight++;
        all.push(c.connect().catch(e => { stats.connectFailures++; if (stats.connectFailures < 5) console.error('[worker] connect:', e.message); }).finally(() => inflight--));
        if (gap) await sleep(gap);
      }
      await Promise.all(all);
      process.send({type: 'connected', setup, snapshotUrls: [...snapshotUrls]});
    } else if (msg.cmd === 'run') {
      // Counters restart for the measured window.
      for (const k of Object.keys(stats)) stats[k] = 0;
      hist = newHists();
      running = true;
      runCpu = process.cpuUsage();
      runStarted = now();
      loopDelay = monitorEventLoopDelay({resolution: 10});
      loopDelay.enable();
      for (const c of clients) {
        if (c.editor) { c.editLoop(); c.presenceLoop(cfg.presenceHz); } else c.presenceLoop(cfg.viewerPresenceHz);
      }
      process.send({type: 'running'});
    } else if (msg.cmd === 'stop') {
      running = false;
      const used = process.cpuUsage(runCpu);
      loopDelay.disable();
      runStats = {cpuPct: Math.round((used.user + used.system) / 1000 / (now() - runStarted) * 100),
        loopDelayP99: +(loopDelay.percentile(99) / 1e6).toFixed(1), loopDelayMax: +(loopDelay.max / 1e6).toFixed(1)};
      // Wait for the writes in flight to be acknowledged.
      const until = Date.now() + 20000;
      while (clients.some(c => c.pending.length && !c.closed) && Date.now() < until) await sleep(50);
      process.send({type: 'stopped', unacked: clients.reduce((n, c) => n + c.pending.length, 0)});
    } else if (msg.cmd === 'report') {
      const cpu = process.cpuUsage();
      process.send({type: 'report', stats, hist: Object.fromEntries(Object.entries(hist).map(([k, h]) => [k, h.counts])),
        digests: clients.filter(c => c.track).map(c => ({kind: c.kind, idx: c.idx, board: c.board, closed: !!c.closed, digest: c.digest()})),
        cpu: (cpu.user + cpu.system) / 1000, run: runStats});
    } else if (msg.cmd === 'digests') {
      process.send({type: 'digests', digests: clients.filter(c => c.track).map(c => ({kind: c.kind, idx: c.idx, board: c.board, closed: !!c.closed, digest: c.digest()}))});
    } else if (msg.cmd === 'close') {
      for (const c of clients) { c.closing = true; c.ws?.close(); c.sink?.destroy(); }
      await sleep(200);
      process.exit(0);
    }
  } catch (e) {
    console.error('[worker]', e);
    process.send({type: 'fatal', error: String(e.stack || e)});
  }
});
