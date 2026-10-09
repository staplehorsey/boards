// No implicit undelete (docs/COLLAB-AUDIT.md, 7 and 11): a write that doesn't
// say it restores an item leaves its deletion as it is; undo of a delete says
// so, and restores it for everyone; a connector that arrives attached to a
// deleted note goes, as a local delete takes it.
//
//   node tests/server/no-undelete.mjs     (needs a server: see tests/server/lib.mjs)
import {BASE, api, assert, launchBrowser, login, waitFor} from './lib.mjs';
import {call, email, openBoard, serverItems, waitItems} from './collab-audit-lib.mjs';

const browser = await launchBrowser();
const ok = label => console.log(`  ✓ ${label}`);
const sleep = ms => new Promise(r => setTimeout(r, ms));
try {
  const alice = await login(browser, 'Alice');
  const workspace = await alice.page.evaluate(() => window.__boards.workspaceId());
  const {['invite-url']: url} = await api(alice.page, 'workspace.invite', {'workspace-id': workspace, email: email('Bob')});
  const bob = await login(browser, 'Bob', new URL(url).pathname);
  const {token} = await api(alice.page, 'account.create-api-token', {name: 'undelete'});
  const mcp = async (name, args) => {
    const res = await (await fetch(`${BASE}/mcp`, {method: 'POST', headers: {'content-type': 'application/json', authorization: `Bearer ${token}`},
      body: JSON.stringify({jsonrpc: '2.0', id: 1, method: 'tools/call', params: {name, arguments: args}})})).json();
    return JSON.parse(res.result.content[0].text);
  };
  const board = await mcp('create_board', {workspace_id: workspace, title: 'Undelete'});
  const boardId = board.board_id || board.id || board['item-id'];
  const {refs} = await mcp('add_objects', {board_id: boardId, objects: [
    {type: 'sticky', ref: 'a', x: 100, y: 100, text: 'A'}, {type: 'sticky', ref: 'b', x: 700, y: 100, text: 'B'},
    {type: 'sticky', ref: 'c', x: 100, y: 600, text: 'C'}]});
  for (const p of [alice, bob]) { await openBoard(p, boardId); await waitItems(p, Object.values(refs)); }
  const ev = (p, fn, ...args) => p.page.evaluate(([fn, args]) => window.__audit[fn](...args), [fn, args]);
  const deleted = async (p, id) => !!(await p.page.evaluate(id => window.__audit.item(id), id))?.deleted;
  const onServer = async id => (await serverItems('Alice', workspace, [id]))[id];

  // ---- The API: a write that doesn't restore leaves the deletion; one that does, undeletes.
  await ev(alice, 'remove', refs.c);
  await waitFor(async () => (await onServer(refs.c)).deleted, {message: 'C deleted on the server'});
  const c = await onServer(refs.c);
  const write = restore => call('Alice', 'items.sync', {'workspace-id': workspace, since: 1e12,
    items: [{'item-id': refs.c, 'parent-id': boardId, 'item-type': 'object', data: '["^ ","~:object-type","~:simple-note"]', title: '', deleted: false, ...(restore ? {restore: true} : {})}]});
  await write(false);
  assert.ok((await onServer(refs.c)).deleted, 'a write without restore leaves it deleted');
  await write(true);
  assert.ok(!(await onServer(refs.c)).deleted, 'a write with restore undeletes it');
  void c;
  ok('the API: only a write that restores undeletes');

  // ---- Undo of a delete restores it, for everyone.
  await ev(alice, 'checkpoint');
  await ev(alice, 'remove', refs.a);
  await ev(alice, 'checkpoint');
  await waitFor(() => deleted(bob, refs.a), {message: 'A deleted at Bob'});
  await waitFor(async () => (await onServer(refs.a)).deleted, {message: 'A deleted on the server'});
  await ev(alice, 'undo');
  await waitFor(async () => !(await onServer(refs.a)).deleted, {message: 'A restored on the server'});
  await waitFor(async () => !(await deleted(bob, refs.a)), {message: 'A restored at Bob'});
  ok('undo of a delete restores it on the server and for the other person');

  // ---- A connector attached to a note deleted at the same moment goes everywhere.
  const conn = crypto.randomUUID();
  const connector = {'item-id': '#u:' + conn, 'parent-id': '#u:' + boardId, 'item-type': ':object',
    data: {'object-type': ':connector', 'from-id': '#u:' + refs.b, 'to-id': '#u:' + refs.a, 'from-rel': {rx: 1, ry: 0.5}, 'to-rel': {rx: 0, ry: 0.5},
      style: {}, content: {}, v: 91}};
  await Promise.all([ev(alice, 'remove', refs.b), ev(bob, 'add', connector)]);
  await sleep(3000);
  for (const p of [alice, bob]) assert.ok(await deleted(p, conn), `${p.name}: the connector to the deleted note went`);
  assert.ok((await onServer(conn))?.deleted, 'the connector is deleted on the server');
  assert.ok((await onServer(refs.b)).deleted, 'and the note stays deleted');
  ok('a connector attached to a note deleted at the same moment goes, everywhere');
  console.log('ok no-undelete');
} catch (e) {
  console.error('FAILED no-undelete:', e);
  process.exitCode = 1;
} finally {
  await browser.close();
}
