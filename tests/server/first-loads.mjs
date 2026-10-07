// First loads (items.sync from 0, items.sync-shared) are built once and
// shared by everyone loading the same thing (server/src/loads.rs): what was
// written just before a load is always in it. A team's section, a new board,
// a share, a new object: each written and loaded at once, several times over,
// with the load warmed up just before so a cached one is there to be wrong.
//
//   node tests/server/first-loads.mjs     (needs a server: see tests/server/lib-api.mjs)
import {BASE, assert, join, user, transit} from './lib-api.mjs';

const alice = user('Alice');
const bob = user('Bob');
const w = await alice.workspace();
await bob.call('account.get-user');
const load = () => alice.call('items.sync', {'workspace-id': w, since: 0});
const ids = body => new Set(body.items.map(i => i['item-id']));
const section = (await load()).items.find(i => i['item-type'] === 'section')['item-id'];
const uuid = () => crypto.randomUUID();
const board = (id, parent) => ({'item-id': id, 'parent-id': parent, 'item-type': 'file', data: transit({':title': 'Board', ':file-type': ':board'}), title: 'Board'});
const sticky = (id, parent) => ({'item-id': id, 'parent-id': parent, 'item-type': 'object', data: transit({':object-type': ':simple-note'}), title: ''});

let failures = 0;
const check = (ok, what) => { if (!ok) { failures++; console.error(`  ✗ ${what}`); } };

for (let i = 0; i < 5; i++) {
  // A team: its section is in the next load.
  await load();
  const {'section-id': teamSection} = await alice.call('team.create', {'workspace-id': w, name: `Team ${i}`});
  check(ids(await load()).has(teamSection), `round ${i}: the new team's section in the workspace's first load`);

  // A board: in the workspace's next load.
  await load();
  const b = uuid();
  await alice.write(w, [board(b, section)]);
  check(ids(await load()).has(b), `round ${i}: the new board in the workspace's first load`);

  // Shared with Bob: he opens it at once, and sees what is added to it at once.
  await alice.call('items.share', {'item-id': b, email: bob.email, role: 'viewer'});
  const shared = await bob.call('items.sync-shared', {'item-id': b});
  check(shared.role === 'viewer' && ids(shared).has(b), `round ${i}: the board shared with Bob opens for him`);
  const o = uuid();
  await alice.write(w, [sticky(o, b)]);
  check(ids(await bob.call('items.sync-shared', {'item-id': b})).has(o), `round ${i}: what was just added in Bob's first load`);
  // Made an editor: his next load says so.
  await alice.call('items.share', {'item-id': b, email: bob.email, role: 'editor'});
  check((await bob.call('items.sync-shared', {'item-id': b})).role === 'member', `round ${i}: Bob's new role in his first load`);
}

// Members' private sections: the load the members share has none; each has
// their own added, at once, and never anyone else's.
{
  const carol = user('Carol');
  await join(alice, w, carol, 'member');
  const sections = async who => (await who.call('account.get-user')).workspaces.find(x => x['workspace-id'] === w);
  const alicePrivate = (await sections(alice))['private-section-id'];
  const carolPrivate = (await sections(carol))['private-section-id'];
  for (let i = 0; i < 3; i++) {
    const carolLoad = () => carol.call('items.sync', {'workspace-id': w, since: 0});
    await load(); await carolLoad();
    const mine = uuid(), hers = uuid();
    await alice.write(w, [board(mine, alicePrivate)]);
    await carol.write(w, [board(hers, carolPrivate)]);
    const [a, c] = [ids(await load()), ids(await carolLoad())];
    check(a.has(mine) && a.has(alicePrivate), `round ${i}: Alice's private board in her first load`);
    check(c.has(hers) && c.has(carolPrivate), `round ${i}: Carol's private board in hers`);
    check(!a.has(hers) && !a.has(carolPrivate), `round ${i}: nothing of Carol's private section in Alice's load`);
    check(!c.has(mine) && !c.has(alicePrivate), `round ${i}: nothing of Alice's private section in Carol's load`);
  }
}

// Snapshots: a first load as a signed URL, served to anyone who has it (no
// cookies: a CDN may keep it), kept a year; the same items as inline; a
// changed URL is refused; and a write moves the next load to a new URL.
{
  const inline = await load();
  const asked = await alice.call('items.sync', {'workspace-id': w, since: 0, 'snapshot?': true});
  check(typeof asked.snapshot === 'string' && asked.snapshot.startsWith('/snapshots/'), 'a first load names its snapshot');
  const res = await fetch(`${BASE}${asked.snapshot}`);
  check(res.status === 200, `the snapshot is served to anyone with its URL: ${res.status}`);
  check(/max-age=31536000/.test(res.headers.get('cache-control') || '') && /public/.test(res.headers.get('cache-control')), 'kept a year, by anyone');
  const snap = await res.json();
  const together = new Set([...snap.items, ...asked.items].map(i => i['item-id']));
  check(together.size === ids(inline).size && [...ids(inline)].every(id => together.has(id)), 'the snapshot and the caller\'s own items are the inline load');
  const forged = asked.snapshot.replace(/\/[0-9a-f]{32}\.json$/, '/' + '0'.repeat(32) + '.json');
  check((await fetch(`${BASE}${forged}`)).status === 404, 'a changed URL is refused');
  await alice.write(w, [board(uuid(), section)]);
  const after = await alice.call('items.sync', {'workspace-id': w, since: 0, 'snapshot?': true});
  check(after.snapshot !== asked.snapshot, 'after a write, a new snapshot');
  // A guest's: the shared board.
  const guest = await bob.call('items.sync-shared', {'item-id': (await load()).items.find(i => i['item-type'] === 'file')['item-id'], 'snapshot?': true}).catch(() => null);
  if (guest) check(typeof guest.snapshot === 'string' && guest.role, 'a guest\'s first load names its snapshot too');
}

assert.equal(failures, 0, `${failures} first loads missed what was written just before, or had what isn't the caller's`);
console.log('ok first-loads');
