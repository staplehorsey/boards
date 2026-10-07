// First loads of a workspace while one of its boards is busy: a member's
// items.sync from 0 (gzipped, as the browser asks), again and again, while
// an editor writes to one board (from a process of its own, so that undoing
// the loads' gzip here doesn't hold its writes back). Each write makes the
// cached load stale (server/src/loads.rs); how much is read again is what
// this measures.
//
//   perf/restart.sh  (or BIN=… perf/restart.sh; perf/campaign-loads.sh compares binaries)
//   node perf/loads-bench.mjs --boards 10 --objects 1000 --loads 200 --writes-hz 20 --label mine
//
// Prints the load times (p50 / p95 / max), the writes' (p50 / p95) and the
// server's CPU while loading; appends to results/loads-bench.jsonl.
import {fork} from 'node:child_process';
import {readFileSync, existsSync, appendFileSync} from 'node:fs';
import {api, board, devLogin, median, pct, pool, request, sleep, sticky, now} from './lib.mjs';

// The writer: writes a sticky to `board` `hz` times a second until told to stop.
if (process.argv.includes('--writer')) {
  let writing = true;
  const times = [];
  process.on('message', async m => {
    if (m.cmd === 'stop') { writing = false; return; }
    const {base, cookie, w, board: b, hz} = m;
    process.send({ready: true});
    while (writing) {
      const t = now();
      await api(base, cookie, 'items.sync', {'workspace-id': w, since: 1e12, items: [sticky(b, {x: Math.random() * 4000, y: Math.random() * 3000, text: `Busy ${times.length}`})]});
      times.push(now() - t);
      await sleep(1000 / hz);
    }
    process.send({times});
    process.exit(0);
  });
} else {
  await main();
}

async function main() {
  const args = Object.fromEntries(process.argv.slice(2).reduce((acc, a, i, xs) => {
    if (a.startsWith('--')) acc.push([a.slice(2), xs[i + 1]?.startsWith('--') || xs[i + 1] === undefined ? 'true' : xs[i + 1]]);
    return acc;
  }, []));
  const HERE = new URL('.', import.meta.url).pathname;
  const base = args.base || 'http://127.0.0.1:8190';
  const boards = +(args.boards ?? 10), objects = +(args.objects ?? 1000), loads = +(args.loads ?? 200);
  const hz = +(args['writes-hz'] ?? 20), concurrency = +(args.concurrency ?? 4), label = args.label || 'loads';
  const pid = existsSync(`${HERE}.cache/server.pid`) ? +readFileSync(`${HERE}.cache/server.pid`, 'utf8') : null;
  const cpu = () => { try { const st = readFileSync(`/proc/${pid}/stat`, 'utf8').split(') ')[1].split(' '); return (+st[11] + +st[12]) / 100; } catch { return null; } };

  const run = Date.now().toString(36);
  const owner = await devLogin(base, `perf-loads-owner-${run}@perf.test`, 'Owner');
  const member = await devLogin(base, `perf-loads-member-${run}@perf.test`, 'Member');
  const {['workspace-id']: w} = await api(base, owner, 'workspace.create', {name: `loads ${label}`});
  const section = (await api(base, owner, 'items.sync', {'workspace-id': w, since: 0})).items.find(i => i['item-type'] === 'section')['item-id'];
  const ids = [];
  for (let b = 0; b < boards; b++) {
    const item = board(section, `Board ${b + 1}`);
    ids.push(item['item-id']);
    await api(base, owner, 'items.sync', {'workspace-id': w, since: 0, items: [item]});
    for (let i = 0; i < objects; i += 250) {
      const batch = Array.from({length: Math.min(250, objects - i)}, (_, k) => sticky(item['item-id'], {x: ((i + k) % 50) * 260, y: Math.floor((i + k) / 50) * 260, text: `Note ${i + k}`}));
      await api(base, owner, 'items.sync', {'workspace-id': w, since: 1e12, items: batch});
    }
  }
  const {['invite-url']: url} = await api(base, owner, 'workspace.invite', {'workspace-id': w, email: `x${run}@perf.test`, role: 'viewer'});
  await request(base, new URL(url).pathname, {headers: {cookie: member}});

  const writer = fork(new URL(import.meta.url).pathname, ['--writer']);
  const next = () => new Promise(r => writer.once('message', r));
  writer.send({base, cookie: owner, w, board: ids[0], hz});
  await next();
  await sleep(500);
  const times = [];
  const c0 = cpu(), t0 = now();
  let bytes = 0;
  await pool(Array.from({length: loads}), concurrency, async () => {
    const t = now();
    const res = await api(base, member, 'items.sync', {'workspace-id': w, since: 0}, {raw: true});
    times.push(now() - t);
    bytes += res.bytes;
  });
  const secs = (now() - t0) / 1000, c1 = cpu();
  writer.send({cmd: 'stop'});
  const {times: writeTimes} = await next();
  const out = {label, at: new Date().toISOString(), boards, objects, loads, hz, concurrency, writes: writeTimes.length,
    p50: +median(times).toFixed(1), p95: +pct(times, 0.95).toFixed(1), max: +Math.max(...times).toFixed(1),
    writeP50: +median(writeTimes).toFixed(1), writeP95: +pct(writeTimes, 0.95).toFixed(1),
    loadsPerSec: +(loads / secs).toFixed(1), cpuPct: c0 != null ? Math.round((c1 - c0) / secs * 100) : null, kbEach: Math.round(bytes / loads / 1024)};
  console.log(JSON.stringify(out));
  appendFileSync(`${HERE}results/loads-bench.jsonl`, JSON.stringify(out) + '\n');
  process.exit(0);
}
