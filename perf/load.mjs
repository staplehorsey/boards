// Load test of one board's live collaboration: N editors and M viewers on
// one board, speaking the real protocol (see perf/worker.mjs and
// perf/README.md).
//
//   perf/server.sh &                      # a release server on :8190, database lane_q
//   node perf/load.mjs --editors 10 --viewers 500 --objects 2000 --duration 30
//
// Options (defaults in brackets):
//   --base URL [http://127.0.0.1:8190]  --db NAME [lane_q]  --pid PID [perf/.cache/server.pid]
//   --bases URL,URL,…: several server processes, clients spread over them  --pids FILE: their pids
//   --editors N [10]  --viewers M [10]  --mode link|member [link]: how viewers come in
//   --objects K [2000]: the board's objects at the start
//   --boards B [1]: B boards in the workspace, each with K objects; editors and viewers spread over them
//   --diffs 0|1 [0]: an editor's writes to objects the server has go as diffs of their data (the web client's)
//   --rooms 0|1 [0]: clients say which board they have open (rooms per board; a server from before them refuses it)
//   --duration S [30]  --edit-interval MS [1000]: mean pause between an editor's actions
//   --presence-hz H [10]: an editor's pointer updates per second
//   --viewer-presence-hz H [0]: a viewer's presence (its view, its pointer as it moves)
//   --workers W [3]  --track T [20]: clients (of each kind) that keep full state to check convergence
//   --connect-rate R [300]: new connections per second  --label NAME
//   --sample S [200]: viewers that measure latency (the others only count bytes)
import {fork, execFileSync} from 'node:child_process';
import {readFileSync, writeFileSync, mkdirSync, existsSync, appendFileSync, readdirSync} from 'node:fs';
import {randomUUID} from 'node:crypto';
import os from 'node:os';
import {api, board, devLogin, Hist, median, pct, pool, request, sleep, sticky, now} from './lib.mjs';

const args = Object.fromEntries(process.argv.slice(2).reduce((acc, a, i, xs) => {
  if (a.startsWith('--')) acc.push([a.slice(2), xs[i + 1]?.startsWith('--') || xs[i + 1] === undefined ? 'true' : xs[i + 1]]);
  return acc;
}, []));
const HERE = new URL('.', import.meta.url).pathname;
const opt = {
  base: args.base || args.bases?.split(',')[0] || 'http://127.0.0.1:8190',
  // Several server processes: clients spread over them, round robin (as a load balancer would).
  bases: args.bases ? args.bases.split(',') : null,
  db: args.db || 'lane_q',
  editors: +(args.editors ?? 10),
  viewers: +(args.viewers ?? 10),
  mode: args.mode || 'link',
  objects: +(args.objects ?? 2000),
  boards: +(args.boards ?? 1),
  rooms: (args.rooms ?? '0') !== '0',
  diffs: (args.diffs ?? '0') !== '0',
  duration: +(args.duration ?? 30),
  editIntervalMs: +(args['edit-interval'] ?? 1000),
  presenceHz: +(args['presence-hz'] ?? 10),
  viewerPresenceHz: +(args['viewer-presence-hz'] ?? 0),
  // 1: presence as the web client sends it since docs/REALTIME.md: what changed (`delta`) after the first.
  presenceDelta: args['presence-delta'] === '1',
  workers: +(args.workers ?? 3),
  track: +(args.track ?? 20),
  connectRate: +(args['connect-rate'] ?? 300),
  sample: +(args.sample ?? 200),
  label: args.label || 'run',
  // Guests catch up with items.sync-shared since their stag (the client since
  // the initial-load change); --guest-since 0 for the client before it.
  guestSince: (args['guest-since'] ?? '1') !== '0',
  // First loads as snapshots (--snapshots 0: inline, as before them).
  snapshots: (args.snapshots ?? '1') !== '0',
};
const log = (...xs) => console.log(`[${new Date().toISOString().slice(11, 19)}]`, ...xs);

// ---------------------------------------------------------------------------
// Users (cached: their sessions last 30 days)

mkdirSync(`${HERE}.cache`, {recursive: true});
mkdirSync(`${HERE}results`, {recursive: true});
const cacheFile = `${HERE}.cache/users-${opt.db}.json`;
const cache = existsSync(cacheFile) ? JSON.parse(readFileSync(cacheFile, 'utf8')) : {};
async function users(prefix, n) {
  const names = Array.from({length: n}, (_, i) => `${prefix}${i}`);
  const missing = names.filter(k => !cache[k]);
  if (missing.length) {
    log(`signing in ${missing.length} ${prefix} users`);
    await pool(missing, 32, async k => { cache[k] = await devLogin(opt.base, `perf-${k}@perf.test`, `${prefix} ${k.slice(prefix.length)}`); });
    writeFileSync(cacheFile, JSON.stringify(cache));
  }
  return names.map(k => cache[k]);
}

// ---------------------------------------------------------------------------
// Server and database samples

// The server's processes: --pids <file> (one pid a line, perf/cluster.sh), or the one of perf/server.sh.
const pids = (args.pids ? readFileSync(args.pids, 'utf8') : args.pid || (existsSync(`${HERE}.cache/server.pid`) ? readFileSync(`${HERE}.cache/server.pid`, 'utf8') : ''))
  .split(/\s+/).filter(Boolean).map(Number);
function sampleOne(pid) {
  try {
    const stat = readFileSync(`/proc/${pid}/stat`, 'utf8').split(') ')[1].split(' ');
    const status = readFileSync(`/proc/${pid}/status`, 'utf8');
    return {cpu: (+stat[11] + +stat[12]) / 100, rss: +/VmRSS:\s+(\d+)/.exec(status)[1] / 1024,
      threads: +/Threads:\s+(\d+)/.exec(status)[1], fds: readdirSync(`/proc/${pid}/fd`).length};
  } catch { return null; }
}
// All of them together (CPU 100 = one core), and each.
function procSample() {
  const each = pids.map(sampleOne).filter(Boolean);
  if (!each.length) return null;
  const sum = k => each.reduce((n, s) => n + s[k], 0);
  return {t: Date.now(), cpu: sum('cpu'), rss: sum('rss'), threads: sum('threads'), fds: sum('fds'), each};
}
const samples = [];
const sampler = setInterval(() => { const s = procSample(); if (s) samples.push({...s, phase}); }, 1000);
let phase = 'setup';

function dbStats() {
  try {
    const out = execFileSync('docker', ['exec', 'boards-db-1', 'psql', '-U', 'boards', '-d', opt.db, '-At', '-F', ',', '-c',
      `SELECT xact_commit, xact_rollback, tup_returned, tup_fetched, tup_inserted, tup_updated, blks_read, blks_hit, (SELECT count(*) FROM pg_stat_activity WHERE datname = '${opt.db}') FROM pg_stat_database WHERE datname = '${opt.db}'`]).toString().trim();
    const [commits, rollbacks, returned, fetched, inserted, updated, read, hit, backends] = out.split(',').map(Number);
    return {t: Date.now(), commits, rollbacks, returned, fetched, inserted, updated, read, hit, backends};
  } catch (e) { return null; }
}
const loadAvg = () => os.loadavg()[0];

// ---------------------------------------------------------------------------
// Setup: a fresh workspace and board, the editors as members, the viewers
// as members (viewer role) or through a link share.

const [owner] = await users('owner', 1);
const editorCookies = await users('editor', opt.editors);
const viewerCookies = await users('viewer', opt.viewers);

const t0 = now();
const {['workspace-id']: workspaceId} = await api(opt.base, owner, 'workspace.create', {name: `perf ${opt.label}`});
const roots = await api(opt.base, owner, 'items.sync', {'workspace-id': workspaceId, since: 0});
const section = roots.items.find(i => i['item-type'] === 'section')['item-id'];
const boardIds = [];
const objectsByBoard = {};
for (let b = 0; b < opt.boards; b++) {
  const boardItem = board(section, `Load test ${opt.label}${opt.boards > 1 ? ` ${b + 1}` : ''}`);
  const id = boardItem['item-id'];
  boardIds.push(id);
  await api(opt.base, owner, 'items.sync', {'workspace-id': workspaceId, since: 0, items: [boardItem]});
  const ids = objectsByBoard[id] = [];
  for (let i = 0; i < opt.objects; i += 250) {
    const batch = Array.from({length: Math.min(250, opt.objects - i)}, (_, k) => {
      const n = i + k;
      return sticky(id, {x: (n % 50) * 260, y: Math.floor(n / 50) * 260, text: `Note ${n}`});
    });
    ids.push(...batch.map(b => b['item-id']));
    await api(opt.base, owner, 'items.sync', {'workspace-id': workspaceId, since: 1e12, items: batch});
  }
}
const boardId = boardIds[0];
const objectIds = objectsByBoard[boardId];
// Each client's board: spread over them.
const boardOf = idx => boardIds[idx % boardIds.length];
async function join(cookie, role) {
  const {['invite-url']: url} = await api(opt.base, owner, 'workspace.invite', {'workspace-id': workspaceId, email: `x${randomUUID()}@perf.test`, role});
  const res = await request(opt.base, new URL(url).pathname, {headers: {cookie}});
  if (res.status !== 303 && res.status !== 302 && res.status !== 307) throw new Error(`invite: ${res.status} ${res.body.slice(0, 200)}`);
  // The client reads the account when it boots: that makes the member's
  // private section in the workspace (server/src/private_sections.rs).
  await api(opt.base, cookie, 'account.get-user');
}
await pool(editorCookies, 16, c => join(c, 'member'));
if (opt.mode === 'member') {
  await pool(viewerCookies, 32, c => join(c, 'viewer'));
} else {
  // Anyone with the link can view: the boards' public access.
  for (const id of boardIds) await api(opt.base, owner, 'items.set-public-access', {'item-id': id, access: 'view'});
  await pool(viewerCookies.map((c, idx) => [c, boardOf(idx)]), 32, ([c, id]) => api(opt.base, c, 'items.open-public', {'item-id': id}));
}
log(`setup ${((now() - t0) / 1000).toFixed(1)}s: workspace ${workspaceId}, ${opt.boards} board(s) (${boardId}…) with ${opt.objects} objects each`);

// ---------------------------------------------------------------------------
// Workers

const specs = [
  ...editorCookies.map((cookie, idx) => ({kind: 'editor', idx, cookie, board: boardOf(idx), track: idx < opt.track, measure: true})),
  // Viewers that measure latency: the tracking ones and a sample spread over the rest.
  ...viewerCookies.map((cookie, idx) => ({kind: 'viewer', idx: 100000 + idx, cookie, board: boardOf(idx), track: idx < opt.track,
    measure: idx < opt.track || idx % Math.max(1, Math.round(opt.viewers / opt.sample)) === 0})),
];
if (opt.bases) specs.forEach((s, k) => { s.base = opt.bases[k % opt.bases.length]; });
const W = Math.max(1, Math.min(opt.workers, specs.length));
const workers = Array.from({length: W}, () => fork(`${HERE}worker.mjs`, [], {stdio: 'inherit', execArgv: ['--max-old-space-size=4096']}));
const inbox = workers.map(() => []);
const waiters = workers.map(() => []);
workers.forEach((w, i) => w.on('message', m => {
  if (m.type === 'fatal') { console.error('worker fatal', m.error); process.exit(1); }
  const q = waiters[i];
  if (q.length) q.shift()(m); else inbox[i].push(m);
}));
const next = i => inbox[i].length ? Promise.resolve(inbox[i].shift()) : new Promise(r => waiters[i].push(r));
const all = async (msg) => { workers.forEach(w => w.send(msg)); return Promise.all(workers.map((_, i) => next(i))); };

const cfg = {base: opt.base, workspaceId, boardId, objectIds, objectsByBoard, rooms: opt.rooms, diffs: opt.diffs, mode: opt.mode, editIntervalMs: opt.editIntervalMs,
  presenceHz: opt.presenceHz, viewerPresenceHz: opt.viewerPresenceHz, presenceDelta: opt.presenceDelta, guestSince: opt.guestSince, snapshots: opt.snapshots};
workers.forEach((w, i) => w.send({cmd: 'init', cfg, clients: specs.filter((_, k) => k % W === i)}));
await Promise.all(workers.map((_, i) => next(i)));

// Connect: editors first, then the viewers at the connect rate.
phase = 'connect';
const beforeConnect = procSample();
const connectStart = now();
const connected = await all({cmd: 'connect', rate: opt.connectRate / W, concurrency: Math.max(4, Math.ceil(opt.connectRate / W / 2))});
const connectSecs = (now() - connectStart) / 1000;
const setupTimes = connected.flatMap(m => m.setup);
const snapshotUrls = new Set(connected.flatMap(m => m.snapshotUrls || []));
await sleep(1000);
const afterConnect = procSample();
const ms = xs => ({p50: +median(xs)?.toFixed(1), p95: +pct(xs, 0.95)?.toFixed(1), p99: +pct(xs, 0.99)?.toFixed(1), max: +Math.max(...xs).toFixed(1)});
log(`connected ${setupTimes.length}/${specs.length} in ${connectSecs.toFixed(1)}s; setup ms`, ms(setupTimes.map(s => s.total)));
await sleep(1000);

// Run.
phase = 'run';
const db0 = dbStats();
const p0 = procSample();
const runStart = now();
await all({cmd: 'run'});
for (let s = 0; s < opt.duration; s++) {
  await sleep(1000);
  if ((s + 1) % 10 === 0) {
    const p = procSample();
    log(`  ${s + 1}s: server rss ${p?.rss.toFixed(0)}MB, load ${loadAvg().toFixed(1)}`);
  }
}
const stopped = await all({cmd: 'stop'});
const runSecs = (now() - runStart) / 1000;
const p1 = procSample();
const db1 = dbStats();
phase = 'drain';
await sleep(3000);
const reports = await all({cmd: 'report'});

// ---------------------------------------------------------------------------
// Results

const sum = k => reports.reduce((n, r) => n + r.stats[k], 0);
const hists = {};
for (const r of reports) for (const [k, counts] of Object.entries(r.hist)) (hists[k] ||= new Hist()).merge(new Hist(counts));

// Convergence: every tracking client has the server's version of every item on the board.
const fnv = s => { let h = 0x811c9dc5; for (let i = 0; i < s.length; i++) { h ^= s.charCodeAt(i); h = Math.imul(h, 16777619); } return (h >>> 0).toString(16); };
// (With `since`, the server reads it now rather than giving its first-load
// snapshot, which may be up to 2 s old; every item of this board is past stag 1.)
const boardState = async id => Object.fromEntries((await api(opt.base, owner, 'items.sync-shared', {'item-id': id, since: 1})).items.filter(i => i['parent-id'] === id || i['item-id'] === id)
  .map(i => [i['item-id'], `${i.stag}:${i.deleted ? 'd' : ''}${fnv(i.data)}`]));
// Each board's, by board.
const serverState = async () => Object.fromEntries(await Promise.all(boardIds.map(async id => [id, await boardState(id)])));
let servers = await serverState();
let server = servers[boardId];
const divergence = digests => {
  const out = [];
  for (const d of digests) {
    const server = servers[d.board || boardId];
    const wrong = Object.keys(server).filter(id => d.digest[id] !== server[id]);
    const extra = Object.keys(d.digest).filter(id => !(id in server));
    if (wrong.length || extra.length) out.push({who: `${d.kind}${d.idx}`, closed: d.closed, wrong: wrong.length, extra: extra.length,
      // Whether the client is behind (an older stag: a missed or late update) or has another version at the same stag.
      sample: wrong.slice(0, 3).map(id => ({client: d.digest[id] ?? null, server: server[id]}))});
  }
  return out;
};
const digests = reports.flatMap(r => r.digests);
const diverged = divergence(digests);
// Those behind: do they get there in the end?
let eventually = diverged, waited = 3;
while (eventually.length && waited < 60) {
  await sleep(5000);
  waited += 5;
  servers = await serverState();
  eventually = divergence((await all({cmd: 'digests'})).flatMap(r => r.digests));
}
const expectedWrites = sum('acked');

const cpuSecs = p0 && p1 ? p1.cpu - p0.cpu : null;
const runSamples = samples.filter(s => s.phase === 'run');
const rssMax = Math.max(...samples.map(s => s.rss));
const result = {
  label: opt.label, at: new Date().toISOString(), opt: {...opt, base: undefined},
  git: (() => { try { return execFileSync('git', ['rev-parse', '--short', 'HEAD'], {cwd: HERE}).toString().trim(); } catch { return null; } })(),
  machine: {cpus: os.cpus().length, loadAvg: os.loadavg()},
  connect: {clients: specs.length, connected: setupTimes.length, failures: sum('connectFailures'), secs: +connectSecs.toFixed(1),
    totalMs: ms(setupTimes.map(s => s.total)), loadMs: ms(setupTimes.map(s => s.load)), socketMs: ms(setupTimes.map(s => s.socket)),
    loadKB: +(median(setupTimes.map(s => s.bytes)) / 1024).toFixed(0),
    // First loads as snapshots: how many different ones they named (what a CDN in front would fetch).
    snapshots: opt.snapshots, snapshotUrls: snapshotUrls.size},
  run: {secs: +runSecs.toFixed(1), writes: sum('writes'), acked: sum('acked'), errors: sum('errors'), unacked: stopped.reduce((n, s) => n + s.unacked, 0),
    writesPerSec: +(sum('writes') / runSecs).toFixed(1),
    msgsInPerSec: Math.round(sum('msgsIn') / runSecs), mbInPerSec: +(sum('bytesIn') / runSecs / 1e6).toFixed(2),
    msgsOutPerSec: Math.round(sum('msgsOut') / runSecs), kbOutPerSec: +(sum('bytesOut') / runSecs / 1e3).toFixed(1),
    resyncs: sum('resyncs'), syncs: sum('syncs'), syncMB: +(sum('syncBytes') / 1e6).toFixed(1), closes: sum('closes'), reconnects: sum('reconnects'),
    marksSeen: sum('marksSeen'), presenceSeen: sum('presenceSeen'), presenceFrames: sum('presenceFrames')},
  latency: Object.fromEntries(Object.entries(hists).map(([k, h]) => [k, h.summary()])),
  server: {processes: pids.length, rssEachMB: p1?.each.map(e => Math.round(e.rss)), rssBeforeConnectMB: beforeConnect && +beforeConnect.rss.toFixed(0), rssAfterConnectMB: afterConnect && +afterConnect.rss.toFixed(0),
    kbPerConnection: beforeConnect && afterConnect ? Math.round((afterConnect.rss - beforeConnect.rss) * 1024 / specs.length) : null,
    cpuPct: cpuSecs != null ? +(cpuSecs / runSecs * 100).toFixed(0) : null, rssMB: p1 ? +p1.rss.toFixed(0) : null, rssMaxMB: +rssMax.toFixed(0),
    fds: p1?.fds, threads: p1?.threads,
    cpuPctPeak: runSamples.length > 1 ? Math.max(...runSamples.slice(1).map((s, i) => (s.cpu - runSamples[i].cpu) / ((s.t - runSamples[i].t) / 1000) * 100)).toFixed(0) : null},
  db: db0 && db1 ? {commitsPerSec: Math.round((db1.commits - db0.commits) / runSecs), rowsReadPerSec: Math.round((db1.returned + db1.fetched - db0.returned - db0.fetched) / runSecs),
    insertsPerSec: Math.round((db1.inserted - db0.inserted) / runSecs), updatesPerSec: Math.round((db1.updated - db0.updated) / runSecs), backends: db1.backends} : null,
  // Each worker's CPU in the run (100 = one core) and event-loop delay: when a
  // worker is busy, its latencies include its own delay.
  loadgen: {workers: reports.map(r => r.run)},
  correctness: {tracked: digests.length, serverItems: Object.values(servers).reduce((n, s) => n + Object.keys(s).length, 0), diverged: diverged.length, examples: diverged.slice(0, 5),
    divergedAfter: eventually.length, convergedAfterSecs: eventually.length ? null : waited, stillDiverged: eventually.slice(0, 5),
    lostEdits: sum('writes') - expectedWrites},
};
console.log(JSON.stringify(result, null, 1));
const file = `${HERE}results/${opt.label}-${Date.now()}.json`;
writeFileSync(file, JSON.stringify(result, null, 1));
appendFileSync(`${HERE}results/runs.jsonl`, JSON.stringify(result) + '\n');
log(`wrote ${file}`);
clearInterval(sampler);
workers.forEach(w => w.send({cmd: 'close'}));
await sleep(500);
process.exit(0);
