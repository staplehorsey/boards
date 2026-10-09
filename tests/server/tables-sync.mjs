// Tables sync (docs/COLLAB-AUDIT.md, 15): a table's head and rows (:tb-head,
// :tb-row: its columns and the text of its cells) are written like any item.
// A board table and a doc table, made and typed into by Alice, reach Bob live
// (his board's table is drawn again with the text), are on the server, are
// still there after a reload, and are in the board's history.
//
//   node tests/server/tables-sync.mjs     (needs a server: see tests/server/lib.mjs)
import {BASE, api, assert, launchBrowser, login, ready, waitFor} from './lib.mjs';
import {email, openBoard, serverItems} from './collab-audit-lib.mjs';

const browser = await launchBrowser();
const ok = label => console.log(`  ✓ ${label}`);
try {
  const alice = await login(browser, 'Alice');
  const workspace = await alice.page.evaluate(() => window.__boards.workspaceId());
  const {['invite-url']: url} = await api(alice.page, 'workspace.invite', {'workspace-id': workspace, email: email('Bob')});
  const bob = await login(browser, 'Bob', new URL(url).pathname);
  const {token} = await api(alice.page, 'account.create-api-token', {name: 'tables'});
  const mcp = async (name, args) => {
    const res = await (await fetch(`${BASE}/mcp`, {method: 'POST', headers: {'content-type': 'application/json', authorization: `Bearer ${token}`},
      body: JSON.stringify({jsonrpc: '2.0', id: 1, method: 'tools/call', params: {name, arguments: args}})})).json();
    return JSON.parse(res.result.content[0].text);
  };
  const item = (p, id) => p.page.evaluate(id => window.__audit.item(id), id);
  // A cell's text, as the cell editor saves it: the row with the cell's blocks.
  const typeInCell = (p, rowId, colId, text) => p.page.evaluate(([row, col, text]) => {
    const c = cljs.core, K = s => c.keyword(s);
    c.swap_BANG_(uni.flow.app_db, d => {
      const r = items.state.get_item(d, c.uuid(row));
      const blocks = c.hash_map(c.uuid(crypto.randomUUID()), c.hash_map(K('tag'), K('p'), K('idx'), '10', K('content'), c.vector(text)));
      const next = c.assoc_in(r, c.vector(K('data'), K('cells'), c.uuid(col)), c.hash_map(K('blocks'), blocks, K('marks'), c.PersistentHashSet.EMPTY));
      return board.object.state.upd.update_object(d, next);
    });
  }, [rowId, colId, text]);
  const cellText = (p, rowId) => p.page.evaluate(id => JSON.stringify(window.__audit.item(id)?.data?.cells ?? null), rowId);

  // ---- A board table.
  const madeBoard = await mcp('create_board', {workspace_id: workspace, title: 'Tables'});
  const boardId = madeBoard.board_id || madeBoard.id || madeBoard['item-id'];
  await openBoard(alice, boardId);
  await openBoard(bob, boardId);
  const table = await alice.page.evaluate(b => {
    const c = cljs.core, K = s => c.keyword(s);
    let made;
    c.swap_BANG_(uni.flow.app_db, d => {
      const empty = c.hash_map();
      const rows = c.vector(c.vector(empty, empty), c.vector(empty, empty));
      const [d2, o] = c.into_array(board.clipboard.paste.add_table(d, c.uuid(b), c.hash_map(K('rows'), rows), c.hash_map(K('x'), 100, K('y'), 100)));
      made = window.__audit ? c.clj__GT_js(o) : null;
      return d2;
    });
    const data = made.data;
    const bare = id => id.replace(/^#uuid "(.*)"$/, '$1');
    const rowIds = Object.entries(data.rows).sort((a, b) => a[1].y - b[1].y).map(([id]) => bare(id));
    const colIds = Object.entries(data.cols).sort((a, b) => a[1].x - b[1].x).map(([id]) => bare(id));
    return {id: String(made['item-id']), head: String(data['head-id']), rows: rowIds, cols: colIds};
  }, boardId);
  await typeInCell(alice, table.rows[0], table.cols[0], 'Board cell A1');
  await alice.page.evaluate(id => cljs.core.swap_BANG_(uni.flow.app_db, d => board.table.ops.rendered(d, cljs.core.uuid(id))), table.id);
  await waitFor(async () => (await cellText(bob, table.rows[0]))?.includes('Board cell A1'), {message: 'the board cell at Bob'}).catch(async e => {
    console.log('Alice', await cellText(alice, table.rows[0]), 'Bob', await cellText(bob, table.rows[0]), 'server', JSON.stringify(await serverItems('Alice', workspace, [table.head, ...table.rows])).slice(0, 500), table);
    throw e;
  });
  await waitFor(async () => JSON.stringify((await item(bob, table.id))?.data?.cells ?? '').includes('A1'), {message: 'Bob\'s table drawn with the text'}).catch(async e => {
    for (const p of [alice, bob]) console.log(p.name, JSON.stringify((await item(p, table.id))?.data?.cells ?? null).slice(0, 600));
    throw e;
  });
  ok('a board table\'s cell reaches Bob, and his table is drawn with it');
  const onServer = await serverItems('Alice', workspace, [table.head, ...table.rows]);
  assert.equal(Object.keys(onServer).length, 3, 'the head and both rows on the server');
  assert.ok(JSON.stringify(onServer[table.rows[0]].data).includes('Board cell A1'));
  ok('the head and rows are on the server');

  // ---- A doc table.
  const doc = await mcp('create_doc', {workspace_id: workspace, title: 'Doc with a table', blocks: ['Before the table']});
  const docId = doc.doc_id || doc.id;
  await waitFor(() => alice.page.evaluate(id => !!window.__audit.item(id), docId), {message: 'the doc at Alice'});
  const docTable = await alice.page.evaluate(id => {
    const c = cljs.core, K = s => c.keyword(s);
    let made;
    c.swap_BANG_(uni.flow.app_db, d => {
      const docItem = items.state.get_item(d, c.uuid(id));
      made = page.table.model.new_table(docItem, uni.core.str_index.key_between('9', null), 2, 2);
      return c.reduce((d, i) => items.state.upsert_item_and_sync(d, i), d, made);
    });
    const all = c.clj__GT_js(made);
    const head = all.find(i => i['item-type'] === 'tb-head');
    const bare = id => id.replace(/^#uuid "(.*)"$/, '$1');
    return {head: String(head['item-id']), rows: all.filter(i => i['item-type'] === 'tb-row').map(i => String(i['item-id'])), cols: Object.keys(head.data.cols).map(bare)};
  }, docId);
  await typeInCell(alice, docTable.rows[0], docTable.cols[0], 'Doc cell A1');
  await waitFor(async () => (await cellText(bob, docTable.rows[0]))?.includes('Doc cell A1'), {message: 'the doc cell at Bob'});
  ok('a doc table\'s cell reaches Bob');

  // ---- Both after a reload.
  await alice.page.waitForTimeout(800);
  for (const p of [alice, bob]) { await p.page.reload(); await ready(p.page); await p.page.evaluate(`(${(await import('./collab-audit-lib.mjs')).PAGE_HELPERS.toString()})()`); }
  for (const p of [alice, bob]) {
    assert.ok((await cellText(p, table.rows[0]))?.includes('Board cell A1'), `${p.name}: the board cell after a reload`);
    assert.ok((await cellText(p, docTable.rows[0]))?.includes('Doc cell A1'), `${p.name}: the doc cell after a reload`);
  }
  ok('both survive a reload, for both people');

  // ---- In the board's history.
  const log = await api(alice.page, 'items.list-log', {'item-id': boardId});
  const list = l => Array.isArray(l) ? l : Object.values(l).find(Array.isArray) || [];
  const entries = list(log).map(e => e['item-id']);
  assert.ok(table.rows.every(r => entries.includes(r)) && entries.includes(table.head), 'the table\'s head and rows are in the board\'s history');
  const docLog = await api(alice.page, 'items.list-log', {'item-id': docId});
  assert.ok(list(docLog).some(e => e['item-id'] === docTable.rows[0]), 'the doc table\'s rows are in the doc\'s history');
  ok('the board\'s and the doc\'s history have them');
  console.log('ok tables-sync');
} catch (e) {
  console.error('FAILED tables-sync:', e);
  process.exitCode = 1;
} finally {
  await browser.close();
}
