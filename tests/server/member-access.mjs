// Per-item members' access (server member_access.rs, the share menu's
// "Workspace members", "Workspace editors" and "Workspace viewers"): proofs
// that a setting holds in every path a member reaches items by. Closed ("no
// access"): not in the first load nor a later sync, not read, listed,
// written, commented on, heard live, found or exported by MCP, nor in its
// history; admins and the owner of a private section keep theirs. "Can
// view": read but not written. Opened in someone's private section: the
// others see it, as the setting says. Reset: back to the roles.
//
//   BOARDS_URL=http://localhost:8297 node tests/server/member-access.mjs
import {assert, boardWrite, join, rejects, user} from './lib-api.mjs';
import {comment, folder, proof, report, socket, sticky} from './audit-lib.mjs';
import {BASE} from './lib-api.mjs';
import {api, email, launchBrowser, login, waitFor} from './lib.mjs';

const ids = list => new Set(list.map(i => i['item-id']));
const ann = user('MaAnn'), bob = user('MaBob'), vic = user('MaVic'), cat = user('MaCat');
const w = await ann.workspace('Members access');
await join(ann, w, bob, 'member');
await join(ann, w, vic, 'viewer');
await join(ann, w, cat, 'admin');
const ws = async who => (await who.call('account.get-user')).workspaces.find(x => x['workspace-id'] === w);
const annW = await ws(ann), bobW = await ws(bob);
const shared = annW['shared-section-id'];
const f = folder(shared, 'Board room');
const b = boardWrite({parent: f['item-id'], title: 'Quarterly'});
const note = sticky(b.id, 'Numbers');
await ann.write(w, [f, b.item, note]);
const sees = async (who, id) => ids((await who.call('items.sync', {'workspace-id': w, since: 0})).items).has(id);
const id = (await bob.call('account.get-user'))['user-id'];
const mcp = async (who, name, args) => {
  const {token} = await who.call('account.create-api-token', {name: 'ma'});
  const res = await fetch(`${BASE}/mcp`, {method: 'POST', headers: {'content-type': 'application/json', authorization: `Bearer ${token}`},
    body: JSON.stringify({jsonrpc: '2.0', id: 1, method: 'tools/call', params: {name, arguments: args}})});
  return (await res.json()).result;
};
const mcpText = r => JSON.stringify(r);

await proof('MA-1', 'by default the workspace\'s members have their roles', async () => {
  const m = await bob.call('items.get-member-access', {'item-id': f['item-id']});
  assert.deepEqual([m.kind, m.editors, m.viewers, m['own?']], ['workspace', 'edit', 'view', false]);
  assert.ok(await sees(bob, b.id) && await sees(vic, b.id));
});

// A socket of Bob's, open before the setting.
const live = await socket(`workspace-id=${w}`, {'x-dev-user': bob.email});

await proof('MA-2', 'only the item\'s editors change it; values are checked', async () => {
  await rejects(vic.call('items.set-member-access', {'item-id': f['item-id'], editors: 'none'}), 403);
  await rejects(ann.call('items.set-member-access', {'item-id': f['item-id'], editors: 'all'}), 400);
  await rejects(ann.call('items.set-member-access', {'item-id': f['item-id'], viewers: 'edit'}), 400);
  await ann.call('items.set-member-access', {'item-id': f['item-id'], editors: 'none', viewers: 'none'});
  const m = await ann.call('items.get-member-access', {'item-id': b.id});
  assert.deepEqual([m.editors, m['own?'], m['inherited-from']], ['none', false, f['item-id']]);
});

await proof('MA-3', 'no access: not in the first load nor a later sync, for editors and viewers', async () => {
  for (const who of [bob, vic]) {
    assert.ok(!(await sees(who, f['item-id'])) && !(await sees(who, b.id)) && !(await sees(who, note['item-id'])), who.name);
  }
  await ann.write(w, [{...note, data: note.data.replace('Numbers', 'New numbers')}]);
  const later = ids((await bob.call('items.sync', {'workspace-id': w, since: 1})).items);
  assert.ok(!later.has(note['item-id']) && !later.has(b.id));
});

await proof('MA-4', 'no access: not read, listed, nor in its history', async () => {
  await rejects(bob.call('items.get', {'item-id': b.id}), 403);
  await rejects(bob.call('items.list', {'parent-id': f['item-id']}), 403);
  assert.ok(!ids(await bob.call('items.list', {'parent-id': shared})).has(f['item-id']), 'not in its section\'s list');
  await rejects(bob.call('items.list-log', {'item-id': b.id}), 403);
  await rejects(bob.call('items.get-public-access', {'item-id': b.id}), 403);
});

await proof('MA-5', 'no access: not written, moved, written into, nor commented on', async () => {
  await rejects(bob.write(w, [{...b.item, title: 'Mine'}]), 403);
  await rejects(bob.write(w, [{...b.item, 'parent-id': bobW['private-section-id']}]), 403);
  await rejects(bob.write(w, [boardWrite({parent: f['item-id'], title: 'Planted'}).item]), 403);
  await rejects(bob.write(w, [sticky(b.id, 'Planted')]), 403);
  await rejects(bob.write(w, [comment(b.id, id, 'Hello?')]), 403);
  // Nor on the live socket.
  const m = await live.write([sticky(b.id, 'By socket')]);
  assert.equal(m.type, 'error');
});

await proof('MA-6', 'no access: MCP doesn\'t list, find, read or export it', async () => {
  assert.ok(!mcpText(await mcp(bob, 'list_items', {workspace_id: w})).includes(b.id));
  assert.ok(!mcpText(await mcp(bob, 'search', {workspace_id: w, query: 'Quarterly'})).includes(b.id));
  const got = await mcp(bob, 'get_board', {board_id: b.id});
  assert.ok(got.isError && !mcpText(got).includes('Numbers'), mcpText(got).slice(0, 200));
  const whole = await mcp(bob, 'export', {workspace_id: w});
  assert.ok(!whole.isError, mcpText(whole).slice(0, 200));
  assert.ok(!Buffer.from(whole.structuredContent.file_base64, 'base64').toString('latin1').includes('Quarterly'), 'not in the workspace export');
  const one = await mcp(bob, 'export', {item_id: b.id});
  assert.ok(one.isError);
});

await proof('MA-7', 'no access: never heard live, while what is open still is', async () => {
  const hidden = sticky(b.id, 'Hidden live');
  const open = boardWrite({parent: shared, title: 'Open live'});
  await ann.write(w, [hidden]);
  await ann.write(w, [open.item]);
  const deadline = Date.now() + 10000;
  while (Date.now() < deadline && !live.heard.some(m => JSON.stringify(m).includes(open.id))) await new Promise(r => setTimeout(r, 50));
  assert.ok(live.heard.some(m => JSON.stringify(m).includes(open.id)), 'the open board is heard');
  assert.ok(!live.heard.some(m => JSON.stringify(m).includes(hidden['item-id'])), 'the closed one never');
});

await proof('MA-8', 'admins keep their access', async () => {
  assert.ok(await sees(cat, b.id));
  await cat.write(w, [{...b.item, title: 'Quarterly (admin)'}]);
  await cat.call('items.get', {'item-id': b.id});
});

await proof('MA-9', '"can view" for editors: read, not written; their comments as commenters', async () => {
  await ann.call('items.set-member-access', {'item-id': f['item-id'], editors: 'view', viewers: 'view'});
  assert.ok(await sees(bob, b.id) && await sees(vic, b.id));
  await bob.call('items.get', {'item-id': b.id});
  await rejects(bob.write(w, [{...b.item, title: 'Mine'}]), 403);
  await rejects(bob.write(w, [sticky(b.id, 'No')]), 403);
  await rejects(bob.write(w, [comment(b.id, id, 'Still no')]), 403);
  await ann.call('items.set-member-access', {'item-id': f['item-id'], editors: 'comment'});
  await bob.write(w, [comment(b.id, id, 'Now yes')]);
  await rejects(bob.write(w, [sticky(b.id, 'Not this')]), 403);
  const map = await bob.call('items.member-access-map', {'workspace-id': w});
  assert.equal(map[f['item-id']], 'comment');
});

await proof('MA-10', 'a setting nearer the item decides', async () => {
  await ann.call('items.set-member-access', {'item-id': f['item-id'], editors: 'none', viewers: 'none'});
  await ann.call('items.set-member-access', {'item-id': b.id, editors: 'edit', viewers: 'view'});
  assert.ok(!(await sees(bob, f['item-id'])) && await sees(bob, b.id), 'the board, not its folder');
  await bob.write(w, [sticky(b.id, 'Allowed here')]);
  await ann.call('items.set-member-access', {'item-id': b.id, reset: true});
  assert.ok(!(await sees(bob, b.id)));
});

await proof('MA-11', 'reset: the roles again', async () => {
  await ann.call('items.set-member-access', {'item-id': f['item-id'], reset: true});
  assert.ok(await sees(bob, b.id) && await sees(vic, b.id));
  assert.equal((await ann.call('items.get-member-access', {'item-id': f['item-id']}))['own?'], false);
});

// Bob's private section: closed to the others until he opens a board.
const diary = boardWrite({parent: bobW['private-section-id'], title: 'Diary'});
const page = sticky(diary.id, 'Dear diary');
await bob.write(w, [diary.item, page]);

await proof('MA-12', 'a private board: "Workspace members" have no access by default', async () => {
  const m = await bob.call('items.get-member-access', {'item-id': diary.id});
  assert.deepEqual([m.kind, m.editors, m['owner-id']], ['private', 'none', id]);
  assert.ok(!(await sees(ann, diary.id)) && !(await sees(cat, diary.id)));
  await rejects(ann.call('items.set-member-access', {'item-id': diary.id, editors: 'view'}), 403);
});

await proof('MA-13', 'opened to members: they see and read it as set, not more', async () => {
  await bob.call('items.set-member-access', {'item-id': diary.id, editors: 'view', viewers: 'view'});
  for (const who of [ann, vic, cat]) assert.ok(await sees(who, diary.id) && await sees(who, page['item-id']), who.name);
  assert.ok(!(await sees(ann, bobW['private-section-id'])), 'not the rest of his section');
  await ann.call('items.get', {'item-id': diary.id});
  await rejects(ann.write(w, [sticky(diary.id, 'Hi Bob')]), 403);
  await bob.call('items.set-member-access', {'item-id': diary.id, editors: 'edit', viewers: 'view'});
  await ann.write(w, [sticky(diary.id, 'Hi Bob')]);
  await rejects(vic.write(w, [sticky(diary.id, 'Hi from a viewer')]), 403);
  // The owner keeps all of it, whatever the setting.
  await bob.call('items.set-member-access', {'item-id': diary.id, editors: 'none', viewers: 'none'});
  await bob.write(w, [sticky(diary.id, 'Still mine')]);
  assert.ok(!(await sees(ann, diary.id)));
});

live.close();

await proof('MA-14', 'in the app: a member\'s open page follows a setting (view-only, then gone), live', async () => {
  const browser = await launchBrowser();
  try {
    const dee = await login(browser, 'MaDee');
    // Nothing the page writes is refused (it writes nowhere it may only read).
    const refused = [];
    dee.page.on('websocket', ws => ws.on('framereceived', f => { if (String(f.payload).includes('"type":"error"')) refused.push(String(f.payload)); }));
    const inv = await ann.call('workspace.invite', {'workspace-id': w, email: email('MaDee'), role: 'member'});
    await api(dee.page, 'workspace.accept-invitation', {token: inv['invite-url'].split('/').pop()});
    const plan = boardWrite({parent: shared, title: 'Open plan'});
    await ann.write(w, [plan.item]);
    await dee.page.goto(`${BASE}/?item=${plan.id}`);
    await dee.page.waitForFunction(id => window.__boards?.connected() && window.__boards.selectedId() === id, plan.id, {timeout: 20000});
    const accessOf = () => dee.page.evaluate(id => window.__boards.tree().find(i => i.id === id)?.access ?? null, plan.id).catch(() => undefined);
    assert.equal(await accessOf(), 'readwrite');
    await ann.call('items.set-member-access', {'item-id': plan.id, editors: 'view'});
    // The page reads its workspace again: the board is read-only there.
    await waitFor(async () => (await accessOf()) === 'read', {timeout: 20000, message: 'view-only'});
    await dee.page.goto(`${BASE}/?item=${plan.id}`);
    await dee.page.waitForFunction(id => window.__boards?.connected() && window.__boards.selectedId() === id, plan.id, {timeout: 20000});
    await dee.page.getByText('View', {exact: true}).first().waitFor();
    assert.equal(await dee.page.locator('[data-wc="share-button"]').count(), 0, 'no Share for a viewer');
    await ann.call('items.set-member-access', {'item-id': plan.id, editors: 'none'});
    await waitFor(async () => (await accessOf()) === null, {timeout: 20000, message: 'gone from the page'});
    assert.deepEqual(refused, []);
    await ann.call('items.set-member-access', {'item-id': plan.id, reset: true});
  } finally {
    await browser.close();
  }
});

report('member access');
