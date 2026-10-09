// Server audit (docs/SERVER-AUDIT.md), the proofs with two server processes on
// one database (HUB_BUS=postgres, as behind a load balancer): what each
// process keeps in memory must still hold for both. Each proof asserts what
// the server should do; one that fails is a finding still open.
//
//   BOARDS_URL=http://localhost:8850 BOARDS_URL_2=http://localhost:8855 node tests/server/audit-processes.mjs
//   (both with DEV_AUTH=1, HUB_BUS=postgres and the same DATABASE_URL)
import {BASE, boardWrite, user} from './lib-api.mjs';
import {assert, proof, report, sharedSection, socket, sticky} from './audit-lib.mjs';

const OTHER = process.env.BOARDS_URL_2;
if (!OTHER) { console.log('skipped: set BOARDS_URL_2 (a second process on the same database)'); process.exit(0); }
const bases = [BASE, OTHER];
const at = (base, u) => async (action, params = {}) => {
  const res = await fetch(`${base}/api/${action}`, {method: 'POST', body: JSON.stringify({params}),
    headers: {'content-type': 'application/json', 'x-dev-user': u.email}});
  return res.status;
};

const ann = user('ProcAnn'), zed = user('ProcZed');
await zed.call('account.get-user');
const w = await ann.workspace();
const section = await sharedSection(ann, w);
const b = boardWrite({parent: section, title: 'Two processes'});
await ann.write(w, [b.item]);

console.log('Two processes');

await proof('P1', 'a public link\'s password tries are limited across processes (10 per person)', async () => {
  await ann.call('items.set-public-access', {'item-id': b.id, access: 'view', password: 'right password 1'});
  const statuses = [];
  for (let i = 0; i < 20; i++) statuses.push(await at(bases[i % 2], zed)('items.open-public', {'item-id': b.id, password: `wrong ${i}`}));
  const first429 = statuses.indexOf(429);
  assert.ok(first429 >= 0 && first429 <= 10, `wrong passwords before being stopped: ${first429 < 0 ? 'all 20' : first429}`);
});

await proof('P2', 'visitor sessions per address are limited across processes (30 an hour)', async () => {
  await ann.call('items.set-public-access', {'item-id': b.id, access: 'view', password: null});
  const address = `10.9.${Math.floor(Math.random() * 250)}.${Math.floor(Math.random() * 250)}`;
  const statuses = [];
  for (let i = 0; i < 40; i++) {
    const res = await fetch(`${bases[i % 2]}/api/account.get-visitor-token`, {method: 'POST', body: JSON.stringify({params: {'item-id': b.id}}),
      headers: {'content-type': 'application/json', 'x-dev-client-ip': address}});
    statuses.push(res.status);
  }
  const made = statuses.filter(s => s === 200).length;
  assert.ok(made <= 30, `${made} visitor sessions from one address`);
});

await proof('P3', 'held: a write on one process reaches a socket on the other', async () => {
  const listening = await socket(`workspace-id=${w}`, {'x-dev-user': ann.email}, OTHER);
  const s = sticky(b.id, 'across');
  await ann.write(w, [s]);
  const deadline = Date.now() + 5000;
  while (Date.now() < deadline && !listening.heard.some(m => JSON.stringify(m).includes(s['item-id']))) await new Promise(r => setTimeout(r, 100));
  listening.close();
  assert.ok(listening.heard.some(m => JSON.stringify(m).includes(s['item-id'])), 'the other process\'s socket heard it');
});

report('server audit, two processes');
