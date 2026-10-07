// Group commit and a process that dies (server/src/commit.rs): a server of
// its own is killed (SIGKILL) while many sockets write at once (so writes
// are being committed together), then started again. After each kill:
//
// - every write acknowledged (`written`) is there, whole;
// - no write is there in part: each is all there or not at all;
// - the writes not acknowledged, written again (as the client does when it
//   reconnects), are then all there, whole.
//
//   node perf/crash-test.mjs [--bin server/target/release/boards-server] [--rounds 5] [--sockets 16]
//
// Its own port (8193) and database (lane_q_crash). Exits 1 on any loss.
import {spawn, execFileSync} from 'node:child_process';
import {openSync, readFileSync} from 'node:fs';
import WebSocket from 'ws';
import {api, board, devLogin, sleep, sticky} from './lib.mjs';

const args = Object.fromEntries(process.argv.slice(2).reduce((acc, a, i, xs) => {
  if (a.startsWith('--')) acc.push([a.slice(2), xs[i + 1]?.startsWith('--') || xs[i + 1] === undefined ? 'true' : xs[i + 1]]);
  return acc;
}, []));
const ROOT = new URL('..', import.meta.url).pathname;
const bin = args.bin || `${ROOT}server/target/release/boards-server`;
const port = +(args.port ?? 8193), db = args.db || 'lane_q_crash';
const rounds = +(args.rounds ?? 5), nSockets = +(args.sockets ?? 16), perWrite = +(args.items ?? 4), inflight = +(args.inflight ?? 4);
const base = `http://127.0.0.1:${port}`;
const logFile = `${ROOT}perf/.cache/crash-server.log`;

try { execFileSync('docker', ['exec', 'boards-db-1', 'psql', '-U', 'boards', '-c', `CREATE DATABASE ${db}`], {stdio: 'ignore'}); } catch {}

let server = null;
async function start() {
  server = spawn(bin, [], {
    env: {...process.env, DATABASE_URL: `postgres://boards:devpassword@127.0.0.1:5434/${db}`, BIND: `127.0.0.1:${port}`, PUBLIC_URL: base,
      DEV_AUTH: '1', BILLING: 'off', AUTH: 'builtin', RUST_LOG: 'warn,boards_server::commit=debug', ZITADEL_ISSUER: '', CLIENT_DIR: ''},
    stdio: ['ignore', openSync(logFile, 'a'), openSync(logFile, 'a')],
  });
  for (let i = 0; i < 100; i++) {
    try { const r = await fetch(`${base}/healthz`); if (r.ok) return; } catch {}
    await sleep(200);
  }
  throw new Error('the server did not start');
}
const batches = () => (readFileSync(logFile, 'utf8').match(/committed together/g) || []).length;

await start();
const owner = await devLogin(base, `crash-owner-${Date.now().toString(36)}@perf.test`, 'Owner');
const {['workspace-id']: w} = await api(base, owner, 'workspace.create', {name: 'crash test'});
const section = (await api(base, owner, 'items.sync', {'workspace-id': w, since: 0})).items.find(i => i['item-type'] === 'section')['item-id'];
const b = board(section, 'Crash');
await api(base, owner, 'items.sync', {'workspace-id': w, since: 0, items: [b]});
const boardId = b['item-id'];

let failures = 0;
const fail = what => { failures++; console.error(`  ✗ ${what}`); };

for (let round = 1; round <= rounds; round++) {
  const writes = [];   // {items, acked, error}
  let writing = true;
  const sockets = await Promise.all(Array.from({length: nSockets}, () => new Promise((resolve, reject) => {
    const ws = new WebSocket(`${base.replace('http', 'ws')}/api/events.sub?workspace-id=${w}`, {headers: {cookie: owner}});
    const pending = [];
    const send = () => {
      if (!writing || ws.readyState !== 1) return;
      const x = {items: Array.from({length: perWrite}, () => sticky(boardId, {x: Math.random() * 3000, y: Math.random() * 3000, text: 'crash'})), acked: false, error: null};
      writes.push(x);
      pending.push(x);
      ws.send(JSON.stringify({type: 'write', items: x.items}));
    };
    ws.on('message', d => {
      const m = JSON.parse(d);
      if (m.type === 'hello') { for (let i = 0; i < inflight; i++) send(); resolve(ws); }
      if (m.type === 'written') { pending.shift().acked = true; send(); }
      if (m.type === 'error') { pending.shift().error = m.message; send(); }
    });
    ws.on('error', () => {});
    ws.on('close', () => {});
  })));
  const before = batches();
  await sleep(300 + Math.random() * 1200);
  server.kill('SIGKILL');
  writing = false;
  await new Promise(r => server.once('exit', r));
  sockets.forEach(s => s.terminate());
  const together = batches() - before;
  await start();
  const have = new Set((await api(base, owner, 'items.sync', {'workspace-id': w, since: 0})).items.map(i => i['item-id']));
  const count = x => x.items.filter(i => have.has(i['item-id'])).length;
  const acked = writes.filter(x => x.acked), unacked = writes.filter(x => !x.acked && !x.error);
  for (const x of acked) if (count(x) !== x.items.length) fail(`round ${round}: an acknowledged write is missing ${x.items.length - count(x)} of ${x.items.length} items`);
  for (const x of writes) if (count(x) !== 0 && count(x) !== x.items.length) fail(`round ${round}: a write is there in part (${count(x)} of ${x.items.length})`);
  for (const x of writes) if (x.error) fail(`round ${round}: a write failed: ${x.error}`);
  // The client writes again what wasn't acknowledged.
  for (const x of unacked) await api(base, owner, 'items.sync', {'workspace-id': w, since: 1e12, items: x.items});
  const after = new Set((await api(base, owner, 'items.sync', {'workspace-id': w, since: 0})).items.map(i => i['item-id']));
  for (const x of writes) if (!x.items.every(i => after.has(i['item-id']))) fail(`round ${round}: a write is still missing after writing it again`);
  const committedUnacked = unacked.filter(x => count(x) === x.items.length).length;
  console.log(`round ${round}: ${writes.length} writes, ${acked.length} acknowledged (all there), ${unacked.length} not (${committedUnacked} of them committed before the kill, ${unacked.length - committedUnacked} not), ${together} batches committed together before the kill`);
  if (together === 0) console.log(`  (no batch in this round: group commit off, or too few writes at once)`);
}
server.kill('SIGKILL');
console.log(failures ? `FAILED: ${failures}` : 'ok: nothing acknowledged was lost, nothing was written in part');
process.exit(failures ? 1 : 0);
