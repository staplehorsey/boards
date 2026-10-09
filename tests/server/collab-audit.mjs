// Collaboration audit (docs/COLLAB-AUDIT.md): what happens when two or three
// people change the same things at once. A characterization suite: each
// scenario records what every client and the server end up with, and whether
// someone's change was lost; it fails only when a scenario can't be run.
//
// The clients are real browsers running the app; their edits are made with
// the app's own state functions (the ones its commands call: a dev build keeps
// the namespaces global), so what goes over the wire is what the app sends.
// "At once" means within the same 100 ms, before either side's write has
// reached the other (the client writes every 100 ms).
//
//   BOARDS_URL=http://localhost:8195 node tests/server/collab-audit.mjs [label] [only-substring]
import {mkdirSync, writeFileSync} from 'node:fs';
import {BASE, api, launchBrowser} from './lib.mjs';
import {PAGE_HELPERS, call, email, login, openBoard, serverItems, waitFor, waitItems} from './collab-audit-lib.mjs';

const label = process.argv[2] || 'run';
const only = process.argv[3] || '';
const SETTLE = 3000;
const sleep = ms => new Promise(r => setTimeout(r, ms));
const uuid = () => crypto.randomUUID();

// ---------------------------------------------------------------------------
// What an item says, the same from a client's store and from the server.

function textOf(content) {
  if (!content || typeof content !== 'object') return '';
  const flat = a => Array.isArray(a) ? a.map(x => typeof x === 'string' ? x : Array.isArray(x) ? flat(x) : '').join('') : '';
  return Object.values(content).map(b => flat(b?.content)).join('|');
}
function facts(i) {
  if (!i) return null;
  const d = i.data || {};
  return {x: d.rect?.x, y: d.rect?.y, w: d.rect?.width, color: d.style?.color ?? d['card-color'], text: textOf(d.content), title: d.title,
    deleted: !!i.deleted, parent: i['parent-id'], parentObj: d['parent-object-id'] ?? null, order: d.order ? JSON.stringify(d.order) : null,
    removed: !!d.removed, assigned: d['assigned-to'] ? JSON.stringify(d['assigned-to']) : null, status: d.status ?? null,
    from: d['from-id'] ?? null, to: d['to-id'] ?? null, points: d.points ? JSON.stringify(d.points).slice(0, 60) : (d.waypoints ? JSON.stringify(d.waypoints).slice(0, 60) : null)};
}

// ---------------------------------------------------------------------------

const results = [];
const browser = await launchBrowser();
let alice, bob, carol, workspace, section, token = {};
const people = () => [alice, bob];
const ev = (p, fn, ...args) => p.page.evaluate(([fn, args]) => window.__audit[fn](...args), [fn, args]);
const item = (p, id) => p.page.evaluate(id => window.__audit.item(id), id);
const both = (fa, fb) => Promise.all([fa(), fb()]);

async function mcp(who, name, args) {
  const res = await fetch(`${BASE}/mcp`, {method: 'POST', headers: {'content-type': 'application/json', authorization: `Bearer ${token[who]}`},
    body: JSON.stringify({jsonrpc: '2.0', id: 1, method: 'tools/call', params: {name, arguments: args}})});
  const body = await res.json();
  if (body.result?.isError || body.error) throw new Error(`${name}: ${JSON.stringify(body).slice(0, 400)}`);
  const text = body.result?.content?.[0]?.text;
  try { return JSON.parse(text); } catch { return text; }
}

// A fresh board with both open on it, and `objects` (add_objects specs) on it: their ids by ref.
async function fresh(title, objects = [], {who = people()} = {}) {
  const board = (await mcp('Alice', 'create_board', {workspace_id: workspace, title}));
  const boardId = board.board_id || board.id || board['item-id'] || board.item_id;
  if (!boardId) throw new Error(`create_board answered ${JSON.stringify(board)}`);
  let refs = {};
  if (objects.length) {
    const made = await mcp('Alice', 'add_objects', {board_id: boardId, objects});
    refs = made.refs || {};
    if (!Object.keys(refs).length && Array.isArray(made.ids)) objects.forEach((o, k) => { if (o.ref) refs[o.ref] = made.ids[k]; });
  }
  for (const p of who) await openBoard(p, boardId);
  for (const p of who) await waitItems(p, Object.values(refs));
  return {boardId, refs};
}

// What everyone has of `ids` now: each client and the server.
async function observe(ids, ps = people()) {
  const out = {server: {}};
  const srv = await serverItems('Alice', workspace, ids);
  for (const id of ids) out.server[id] = facts(srv[id]);
  for (const p of ps) {
    out[p.name] = {};
    for (const id of ids) out[p.name][id] = facts(await item(p, id));
  }
  return out;
}
const same = (o, id, k) => [o.server, ...people().map(p => o[p.name])].map(x => JSON.stringify(x[id]?.[k]));
const converged = (o, id) => people().every(p => JSON.stringify(o[p.name][id]) === JSON.stringify(o.server[id]));

async function scenario(area, name, original, fn) {
  if (only && !`${area} ${name}`.includes(only)) return;
  const started = Date.now();
  try {
    const r = await fn();
    results.push({area, name, original, ...r});
    console.log(`  ${r.lost ? '✗ LOST' : '✓'} ${area}: ${name} — ${r.ours} (${((Date.now() - started) / 1000).toFixed(1)}s)`);
  } catch (e) {
    results.push({area, name, original, ours: `could not run: ${e.message.slice(0, 200)}`, lost: null});
    console.log(`  ? ${area}: ${name} — could not run: ${e.message.slice(0, 300)}`);
  }
}

const sticky = (ref, x, y, text, color = 'yellow') => ({type: 'sticky', ref, x, y, text, color});

try {
  // ---- People: Alice owns the workspace, Bob and Carol are members.
  alice = await login(browser, 'Alice');
  workspace = await alice.page.evaluate(() => window.__boards.workspaceId());
  for (const name of ['Bob', 'Carol']) {
    const {['invite-url']: url} = await api(alice.page, 'workspace.invite', {'workspace-id': workspace, email: email(name)});
    const p = await login(browser, name, new URL(url).pathname);
    if (name === 'Bob') bob = p; else carol = p;
  }
  for (const p of [alice, bob, carol]) {
    p.page.on('console', m => { if (m.type() === 'warning' && /Could not place|Attempting to associate/.test(m.text())) (p.warnings ||= []).push(m.text().slice(0, 200)); });
    token[p.name] = (await api(p.page, 'account.create-api-token', {name: 'audit'})).token;
    // WIRE=1: what each client writes over its socket (for diagnosing a scenario).
    if (process.env.WIRE) p.page.on('websocket', ws => ws.on('framesent', f => { if (String(f.payload).includes('"write"')) console.log(`[${p.name} →]`, String(f.payload).slice(0, 600)); }));
  }

  // ======================================================================
  // Board objects
  // ======================================================================

  await scenario('objects', 'two people move the same sticky', 'Each move is a diff of :rect; the later one wins the key, both converge. One move is overridden (expected for the same field).', async () => {
    const {boardId, refs: {s}} = await fresh('move/move', [sticky('s', 100, 100, 'Note')]);
    await both(() => ev(alice, 'translate', boardId, s, 300, 0), () => ev(bob, 'translate', boardId, s, 600, 0));
    await sleep(SETTLE);
    const o = await observe([s]);
    const xs = same(o, s, 'x');
    return {ours: `x everywhere: ${xs.join(' / ')} (server / Alice / Bob); converged: ${converged(o, s)}`, lost: !converged(o, s), severity: converged(o, s) ? 'none' : 'high',
      detail: o};
  });

  const moveVs = async (title, bEdit, bCheck, bName) => {
    const {boardId, refs: {s}} = await fresh(title, [sticky('s', 100, 100, 'Note')]);
    await both(() => ev(alice, 'translate', boardId, s, 400, 0), () => bEdit(s));
    await sleep(SETTLE);
    const o = await observe([s]);
    const moved = o.server[s].x === 500, edited = bCheck(o.server[s]);
    return {ours: `server: moved ${moved}, ${bName} ${edited}; converged ${converged(o, s)}${moved && edited ? '' : ` (x ${o.server[s].x}, color ${o.server[s].color}, w ${o.server[s].w}, text "${o.server[s].text}")`}`,
      lost: !(moved && edited) || !converged(o, s), severity: 'high', detail: o};
  };
  await scenario('objects', 'one moves while the other edits its text', 'Diffs of different keys (:rect, :content): both kept.',
    () => moveVs('move/text', s => ev(bob, 'set', s, ['data', 'content'], {['#u:' + uuid()]: {tag: ':p', idx: '10', content: ['Bob wrote this']}}), x => x.text.includes('Bob wrote this'), 'text edited'));
  await scenario('objects', 'one moves while the other recolors', 'Diffs of different keys (:rect, :style): both kept.',
    () => moveVs('move/color', s => ev(bob, 'set', s, ['data', 'style', 'color'], ':blue'), x => x.color === 'blue', 'recolored'));
  await scenario('objects', 'one moves while the other resizes', 'Both in :rect, but the diff recurses into maps: x from one, width from the other, both kept.',
    () => moveVs('move/resize', s => ev(bob, 'set', s, ['data', 'rect', 'width'], 400), x => x.w === 400, 'resized'));

  await scenario('objects', 'one types for a while; the other moves it meanwhile', 'Each text write is a diff of :content; the move a diff of :rect: both kept.', async () => {
    const {boardId, refs: {s}} = await fresh('typing/move', [sticky('s', 100, 100, 'Note')]);
    const block = '#u:' + uuid();
    const typing = (async () => { for (let k = 1; k <= 8; k++) { await ev(bob, 'set', s, ['data', 'content'], {[block]: {tag: ':p', idx: '10', content: ['Typing '.repeat(k)]}}); await sleep(120); } })();
    await sleep(350);
    await ev(alice, 'translate', boardId, s, 400, 0);
    await typing;
    await sleep(SETTLE);
    const o = await observe([s]);
    const moved = o.server[s].x === 500, typed = o.server[s].text.includes('Typing Typing Typing Typing Typing Typing Typing Typing');
    return {ours: `server: moved ${moved}, all typing ${typed}; Alice sees x ${o.Alice[s].x}; converged ${converged(o, s)}`, lost: !(moved && typed), severity: 'high', detail: o};
  });

  await scenario('objects', 'both edit the same sticky\'s text', 'The text is one key (the block\'s :content): the later write wins it; the other\'s text is lost. The original assumes one editor at a time for an object.', async () => {
    const {refs: {s}} = await fresh('text/text', [sticky('s', 100, 100, 'Note')]);
    const blk = '#u:' + uuid();
    await both(() => ev(alice, 'set', s, ['data', 'content'], {[blk]: {tag: ':p', idx: '10', content: ['Alice text']}}),
      () => ev(bob, 'set', s, ['data', 'content'], {[blk]: {tag: ':p', idx: '10', content: ['Bob text']}}));
    await sleep(SETTLE);
    const o = await observe([s]);
    return {ours: `text everywhere: ${same(o, s, 'text').join(' / ')}; converged ${converged(o, s)}`, lost: true, severity: converged(o, s) ? 'low (as the original)' : 'high', detail: o};
  });

  await scenario('objects', 'one deletes while the other recolors', 'A delete is its own change kind; an update of a deleted item leaves it deleted (rw on its data, :deleted untouched). Stays deleted.', async () => {
    const {refs: {s}} = await fresh('delete/edit', [sticky('s', 100, 100, 'Note')]);
    await both(() => ev(alice, 'remove', s), () => ev(bob, 'set', s, ['data', 'style', 'color'], ':blue'));
    await sleep(SETTLE);
    const o = await observe([s]);
    const del = same(o, s, 'deleted');
    return {ours: `deleted (server / Alice / Bob): ${del.join(' / ')}; color on server ${o.server[s].color}; converged ${converged(o, s)}`,
      lost: !o.server[s].deleted || !converged(o, s), severity: 'medium', detail: o};
  });

  await scenario('objects', 'one groups two notes while the other moves one of them', 'Grouping writes the members\' :parent-object-id, the move their :rect: both kept (grouped and moved).', async () => {
    const {boardId, refs: {a, b}} = await fresh('group/move', [sticky('a', 100, 100, 'A'), sticky('b', 400, 100, 'B')]);
    await ev(alice, 'select', [a, b]);
    await both(() => ev(alice, 'group'), () => ev(bob, 'translate', boardId, a, 0, 300));
    await sleep(SETTLE);
    const o = await observe([a, b]);
    const grouped = !!o.server[a].parentObj && o.server[a].parentObj === o.server[b].parentObj, moved = o.server[a].y === 400;
    return {ours: `server: A grouped ${grouped} (A in ${o.server[a].parentObj}, B in ${o.server[b].parentObj}), A moved ${moved}; converged ${converged(o, a) && converged(o, b)}`,
      lost: !(grouped && moved), severity: 'high', detail: o};
  });

  await scenario('objects', 'one ungroups while the other moves a member', 'Ungrouping writes :parent-object-id, the move :rect: both kept (out of the group, moved).', async () => {
    const {boardId, refs: {a, b}} = await fresh('ungroup/move', [sticky('a', 100, 100, 'A'), sticky('b', 400, 100, 'B')]);
    await ev(alice, 'select', [a, b]);
    await ev(alice, 'group');
    await sleep(SETTLE);
    const g = (await item(alice, a)).data['parent-object-id'];
    await waitFor(async () => (await item(bob, a)).data['parent-object-id'] === g, {message: 'Bob sees the group'});
    await both(() => ev(alice, 'ungroup', g), () => ev(bob, 'translate', boardId, a, 0, 300));
    await sleep(SETTLE);
    const o = await observe([a, b, g]);
    const out = !o.server[a].parentObj, moved = o.server[a].y === 400;
    return {ours: `server: A out of the group ${out} (in ${o.server[a].parentObj}), A moved ${moved}, group deleted ${o.server[g]?.deleted}; converged ${converged(o, a)}`,
      lost: !(out && moved), severity: 'high', detail: o};
  });

  await scenario('connectors', 'one moves a note (its connector re-routes) while the other recolors the connector', 'The move rewrites the connector\'s route keys, the recolor its :style: both kept.', async () => {
    const {boardId, refs: {a, b, c}} = await fresh('connector/move', [sticky('a', 100, 100, 'A'), sticky('b', 700, 100, 'B'), {type: 'connector', ref: 'c', from: 'a', to: 'b'}]);
    const before = (await item(alice, c)).data;
    await both(() => ev(alice, 'translate', boardId, a, 0, 500), () => ev(bob, 'set', c, ['data', 'style', 'color'], ':red'));
    await sleep(SETTLE);
    const aliceRoute = JSON.stringify((await item(alice, c)).data);
    const o = await observe([a, c]);
    const srv = (await serverItems('Alice', workspace, [c]))[c].data;
    const route = d => JSON.stringify(d.path ?? d.points ?? d.waypoints ?? d.rect);
    const rerouted = route(srv) !== route(before);
    const colored = srv.style?.color === 'red';
    return {ours: `server: connector re-routed ${rerouted}, recolored ${colored}; note moved ${o.server[a].y === 600}; connector converged ${converged(o, c)}`,
      lost: !(rerouted && colored), severity: 'high', detail: {o, aliceRoute: aliceRoute.slice(0, 300)}};
  });

  await scenario('connectors', 'one deletes a note while the other edits its connector', 'The delete takes the connector\'s end (or the connector) with it; the edit is an update of what remains: no connector pointing at a deleted note.', async () => {
    const {refs: {a, b, c}} = await fresh('connector/delete', [sticky('a', 100, 100, 'A'), sticky('b', 700, 100, 'B'), {type: 'connector', ref: 'c', from: 'a', to: 'b'}]);
    await both(() => ev(alice, 'remove', a), () => ev(bob, 'set', c, ['data', 'style', 'color'], ':red'));
    await sleep(SETTLE);
    const o = await observe([a, c]);
    const dangling = !o.server[c].deleted && o.server[c].from === a;
    return {ours: `server: note deleted ${o.server[a].deleted}, connector deleted ${o.server[c].deleted}, still attached to the deleted note ${dangling}; converged ${converged(o, c)}`,
      lost: dangling || !converged(o, c), severity: 'medium', detail: o};
  });

  await scenario('mind maps', 'two add a child to the same node at once', 'Each child gets the next order key; equal keys are resolved on arrival (uOb: the later id moves after) and the new key written back: both children, in one order, everywhere.', async () => {
    const {boardId, refs: {m}} = await fresh('mindmap', [{type: 'mindmap', ref: 'm', x: 100, y: 100, text: 'Root'}]);
    const before = new Set((await ev(alice, 'children', boardId)).map(i => i['item-id']));
    await both(() => ev(alice, 'addChild', m), () => ev(bob, 'addChild', m));
    await sleep(SETTLE);
    const kids = (await ev(alice, 'children', boardId)).filter(i => !before.has(i['item-id']) && i.data?.['object-type'] === 'mindmap');
    const ids = kids.map(k => k['item-id']);
    const o = await observe(ids);
    const orders = ids.map(id => o.server[id]?.order);
    await openBoard(carol, boardId);
    const z = {Alice: await ev(alice, 'zIndexed', boardId), Bob: await ev(bob, 'zIndexed', boardId), Carol: await ev(carol, 'zIndexed', boardId)};
    const missing = Object.entries(z).map(([n, l]) => `${n} ${ids.filter(id => !l.includes(id)).length}`).join(', ');
    const lostIdx = Object.values(z).some(l => ids.some(id => !l.includes(id)));
    return {ours: `children on server ${ids.filter(id => o.server[id]).length}; their order keys ${orders.join(' and ')}; missing from the z-order index: ${missing}`,
      lost: lostIdx || orders[0] === orders[1], severity: lostIdx ? 'high' : 'medium', detail: {o, z}};
  });

  await scenario('z-order', 'two bring different objects to the front at once', 'Both take the same top key; the collision is resolved by id on arrival (uOb) and written back: one above the other, the same for everyone.', async () => {
    const {boardId, refs: {a, b, c}} = await fresh('z-order', [sticky('a', 100, 100, 'A'), sticky('b', 150, 150, 'B'), sticky('c', 200, 200, 'C')]);
    await both(() => ev(alice, 'reorder', a, 'top'), () => ev(bob, 'reorder', b, 'top'));
    await sleep(SETTLE);
    const o = await observe([a, b]);
    await openBoard(carol, boardId);
    const z = {Alice: await ev(alice, 'zIndexed', boardId), Bob: await ev(bob, 'zIndexed', boardId), Carol: await ev(carol, 'zIndexed', boardId)};
    const missing = Object.entries(z).map(([n, l]) => `${n} ${[a, b].filter(id => !l.includes(id)).length}`).join(', ');
    const lostIdx = Object.values(z).some(l => !l.includes(a) || !l.includes(b));
    const orderOf = l => JSON.stringify(l.filter(id => id === a || id === b));
    return {ours: `order keys on server A ${o.server[a].order}, B ${o.server[b].order}; missing from the z-order index: ${missing}; stacking ${Object.entries(z).map(([n, l]) => `${n} ${orderOf(l) === JSON.stringify([a, b]) ? 'A<B' : orderOf(l) === JSON.stringify([b, a]) ? 'B<A' : orderOf(l)}`).join(', ')}`,
      lost: lostIdx, severity: lostIdx ? 'high' : 'low', detail: {o, z}};
  });

  await scenario('z-order', 'two add a note at the same moment', 'Each new object takes the top key; the equal keys are resolved on arrival (uOb).', async () => {
    const {boardId} = await fresh('two adds', [sticky('x', 50, 50, 'X')]);
    const [ia, ib] = [uuid(), uuid()];
    const note = (id, x, text) => ({'item-id': '#u:' + id, 'parent-id': '#u:' + boardId, 'item-type': ':object',
      data: {'object-type': ':simple-note', content: {['#u:' + uuid()]: {tag: ':p', idx: '10', content: [text]}}, rect: {x, y: 300, width: 240, height: 240},
        style: {color: ':yellow', 'font-size': ':l1', 'autosize-text?': true}, autosize: true, 'only-block-tag': ':p', marks: {__set: []}, v: 91}});
    await both(() => ev(alice, 'add', note(ia, 100, 'From Alice')), () => ev(bob, 'add', note(ib, 500, 'From Bob')));
    await sleep(SETTLE);
    const o = await observe([ia, ib]);
    await openBoard(carol, boardId);
    const z = {Alice: await ev(alice, 'zIndexed', boardId), Bob: await ev(bob, 'zIndexed', boardId), Carol: await ev(carol, 'zIndexed', boardId)};
    const missing = Object.entries(z).map(([n, l]) => `${n} ${[ia, ib].filter(id => !l.includes(id)).length}`).join(', ');
    const lostIdx = Object.values(z).some(l => !l.includes(ia) || !l.includes(ib));
    return {ours: `order keys A ${o.server[ia]?.order}, B ${o.server[ib]?.order}; missing from the z-order index (not drawn): ${missing}`,
      lost: lostIdx, severity: lostIdx ? 'high' : 'low', detail: {o, z}};
  });

  await scenario('offline', 'one edits offline while the other moves the same note, then reconnects', 'The offline edit is kept as a diff and sent on reconnect: recolored and moved.', async () => {
    const {boardId, refs: {s}} = await fresh('offline', [sticky('s', 100, 100, 'Note')]);
    await bob.ctx.setOffline(true);
    await sleep(500);
    await ev(bob, 'set', s, ['data', 'style', 'color'], ':purple');
    await ev(alice, 'translate', boardId, s, 400, 0);
    await sleep(1500);
    await bob.ctx.setOffline(false);
    await waitFor(() => bob.page.evaluate(() => window.__boards.connected()), {message: 'Bob back', timeout: 40000});
    await sleep(SETTLE);
    const o = await observe([s]);
    const moved = o.server[s].x === 500, colored = o.server[s].color === 'purple';
    return {ours: `server: Alice's move kept ${moved}, Bob's offline color kept ${colored}; converged ${converged(o, s)}`, lost: !(moved && colored), severity: 'high', detail: o};
  });

  // ======================================================================
  // Tables
  // ======================================================================

  await scenario('tables', 'a cell edit reaches the other person and the server at all', 'Rows (:tb-row) are items synced like any other (per-key diffs: different cells of a row merge).', async () => {
    const {boardId} = await fresh('table');
    // A row item as the table code writes one (board.table.ops), with a cell's text.
    const row = uuid();
    await alice.page.evaluate(([b, row]) => {
      const c = cljs.core, K = s => c.keyword(s);
      c.swap_BANG_(uni.flow.app_db, d => board.object.state.upd.update_object(d, c.hash_map(K('item-id'), c.uuid(row), K('parent-id'), c.uuid(b), K('item-type'), K('tb-row'),
        K('data'), c.hash_map(K('head-id'), c.uuid(b), K('idx'), '10', K('order'), c.vector(1), K('cells'), c.hash_map(c.uuid(b), 'cell text')))));
    }, [boardId, row]);
    await sleep(SETTLE);
    const srv = await serverItems('Alice', workspace, [row]);
    const atBob = await item(bob, row);
    return {ours: `row on the server ${!!srv[row]}, at Bob ${!!atBob}${srv[row] ? '' : ': :tb-row (and :tb-head) are not writable: a table\'s cells never leave the browser that typed them'}`,
      lost: !srv[row] || !atBob, severity: 'critical', detail: {srv, atBob}};
  });

  // ======================================================================
  // Tasks, comments, reactions, voting
  // ======================================================================

  await scenario('tasks', 'concurrent changes to different fields of a task (title, assignee, color)', 'Per-key diffs of the task item: all three kept.', async () => {
    const {refs} = await fresh('tasks', [{type: 'stack', ref: 'st', x: 100, y: 100, title: 'Todo', children: [{type: 'card', title: 'Card one'}]}, {type: 'card', ref: 'card', parent: 'st', title: 'Card two'}]);
    const cardId = refs.card;
    const taskId = (await item(alice, cardId))?.data?.['task-ref']?.['item-id'];
    if (!taskId) throw new Error('no task behind the card');
    await waitItems(alice, [taskId]); await waitItems(bob, [taskId]);
    await both(() => ev(alice, 'setMany', taskId, [[['data', 'title'], 'Renamed by Alice']]),
      () => ev(bob, 'setMany', taskId, [[['data', 'card-color'], ':red'], [['data', 'assigned-to'], '#u:' + uuid()]]));
    await sleep(SETTLE);
    const o = await observe([taskId]);
    const t = o.server[taskId];
    const all = t.title === 'Renamed by Alice' && t.color === 'red' && !!t.assigned;
    return {ours: `server: title "${t.title}", color ${t.color}, assigned ${!!t.assigned}; converged ${converged(o, taskId)}`, lost: !all, severity: 'high', detail: o};
  });

  await scenario('comments', 'two comment on the same note at once', 'Each comment is its own item: both kept.', async () => {
    const {boardId, refs: {s}} = await fresh('comments', [sticky('s', 100, 100, 'Note')]);
    await Promise.all([mcp('Alice', 'add_comment', {board_id: boardId, object_id: s, text: 'From Alice'}), mcp('Bob', 'add_comment', {board_id: boardId, object_id: s, text: 'From Bob'})]);
    await sleep(SETTLE);
    const list = JSON.stringify(await mcp('Alice', 'list_comments', {board_id: boardId}));
    const ok = list.includes('From Alice') && list.includes('From Bob');
    return {ours: `both comments listed ${ok}`, lost: !ok, severity: ok ? 'none' : 'high', detail: list.slice(0, 400)};
  });

  await scenario('comments', 'two react to the same comment at once', 'Reactions live in the comment\'s data (:reactions :user-reactions); a per-key diff adds each person\'s: both kept.', async () => {
    const {boardId, refs: {s}} = await fresh('reactions', [sticky('s', 100, 100, 'Note')]);
    const made = await mcp('Alice', 'add_comment', {board_id: boardId, object_id: s, text: 'React here'});
    const cid = made.comment_id || made.id || made['item-id'];
    await sleep(1000);
    await Promise.all([mcp('Alice', 'react_to_comment', {comment_id: cid, emoji: '👍'}), mcp('Bob', 'react_to_comment', {comment_id: cid, emoji: '🎉'})]);
    await sleep(SETTLE);
    const list = JSON.stringify(await mcp('Alice', 'list_comments', {board_id: boardId}));
    const ok = list.includes('👍') && list.includes('🎉');
    return {ours: `both reactions kept ${ok} (server read-modify-write of the comment item)`, lost: !ok, severity: 'medium', detail: list.slice(0, 500)};
  });

  await scenario('comments', 'two react in the app to the same comment at once', 'As above: per-key diff of :reactions.', async () => {
    const {boardId, refs: {s}} = await fresh('reactions app', [sticky('s', 100, 100, 'Note')]);
    const made = await mcp('Alice', 'add_comment', {board_id: boardId, object_id: s, text: 'React here'});
    const cid = made.comment_id || made.id || made['item-id'];
    await waitItems(alice, [cid]); await waitItems(bob, [cid]);
    // As the app's reaction button does (common.comment.state.reactions).
    const react = (p, emoji) => p.page.evaluate(([cid, emoji]) => cljs.core.swap_BANG_(uni.flow.app_db,
      d => common.comment.state.reactions.set_reaction(d, cljs.core.uuid(cid), emoji, true)), [cid, emoji]);
    await both(() => react(alice, '👍'), () => react(bob, '🎉'));
    await sleep(SETTLE);
    const srv = (await serverItems('Alice', workspace, [cid]))[cid];
    const r = JSON.stringify(srv.data.reactions);
    const ok = r.includes('👍') && r.includes('🎉');
    const users = x => JSON.stringify(Object.keys(x?.['user-reactions'] ?? {}).map(k => k.replace(/^#uuid "(.*)"$/, '$1')).sort());
    const atClients = await Promise.all([alice, bob].map(async p => users((await item(p, cid))?.data?.reactions)));
    const same = atClients.every(u => u === users(srv.data.reactions));
    return {ours: `the same at Alice and Bob ${same} (${atClients.join(" / ")} vs server ${users(srv.data.reactions)}); server reactions ${r}`, lost: !ok || !same, severity: 'medium'};
  });

  await scenario('voting', 'two vote at once', 'Votes are the voting service\'s rows, one per vote: all counted.', async () => {
    const {boardId, refs: {s}} = await fresh('voting', [sticky('s', 100, 100, 'Note')]);
    await mcp('Alice', 'voting_start', {board_id: boardId});
    await Promise.all([1, 2, 3].flatMap(() => [mcp('Alice', 'voting_vote', {board_id: boardId, object_id: s, delta: 1}), mcp('Bob', 'voting_vote', {board_id: boardId, object_id: s, delta: 1})]));
    await mcp('Alice', 'voting_end', {board_id: boardId});
    const res = JSON.stringify(await mcp('Alice', 'voting_results', {board_id: boardId}));
    console.log(res);
    const totals = JSON.parse(res).votes || {};
    const total = Object.values(totals).reduce((n, v) => n + (typeof v === 'number' ? v : v?.votes ?? 0), 0);
    return {ours: `votes counted after 6 at once: ${total}`, lost: total !== 6, severity: 'medium', detail: res};
  });

  // ======================================================================
  // Moves in the tree
  // ======================================================================

  await scenario('tree', 'one moves a board into a folder while the other renames it', '"moved" (the parent) and "updated" (data) are separate changes: moved and renamed.', async () => {
    const folder = (await mcp('Alice', 'create_folder', {workspace_id: workspace, title: 'Folder'}));
    const folderId = folder.folder_id || folder.id;
    const {boardId} = await fresh('move/rename');
    await waitItems(bob, [folderId]); await waitItems(alice, [folderId]);
    await alice.page.evaluate(() => {});
    await both(() => alice.page.evaluate(([b, f]) => cljs.core.swap_BANG_(uni.flow.app_db, d => items.state.ops.move_item(d, items.state.get_item(d, cljs.core.uuid(b)), cljs.core.uuid(f))), [boardId, folderId]),
      () => ev(bob, 'set', boardId, ['data', 'title'], 'Renamed by Bob'));
    await sleep(SETTLE);
    const o = await observe([boardId]);
    const moved = o.server[boardId].parent === folderId, renamed = o.server[boardId].title === 'Renamed by Bob';
    return {ours: `server: moved ${moved}, renamed ${renamed}; converged ${converged(o, boardId)}`, lost: !(moved && renamed), severity: 'high', detail: o};
  });

  await scenario('tree', 'one moves a board into a folder the other is deleting', 'The board goes into the folder, which is in the Trash: restoring the folder brings the board back.', async () => {
    const folder = (await mcp('Alice', 'create_folder', {workspace_id: workspace, title: 'Doomed'}));
    const folderId = folder.folder_id || folder.id;
    const {boardId} = await fresh('into deleted folder');
    await waitItems(bob, [folderId]);
    await both(() => alice.page.evaluate(([b, f]) => cljs.core.swap_BANG_(uni.flow.app_db, d => items.state.ops.move_item(d, items.state.get_item(d, cljs.core.uuid(b)), cljs.core.uuid(f))), [boardId, folderId]),
      () => bob.page.evaluate(f => cljs.core.swap_BANG_(uni.flow.app_db, d => items.state.ops.remove_item(d, items.state.get_item(d, cljs.core.uuid(f)))), folderId));
    await sleep(SETTLE);
    const o = await observe([boardId, folderId]);
    return {ours: `server: board in the folder ${o.server[boardId].parent === folderId}, folder removed ${o.server[folderId].removed}, board itself removed ${o.server[boardId].removed}; converged ${converged(o, boardId)}`,
      lost: false, severity: 'low', detail: o};
  });

  // ======================================================================
  // Undo across people
  // ======================================================================

  await scenario('undo', 'I move a note, someone recolors it, I undo', 'Undo applies the inverse diff of my change (rw of :revert): back where it was, still recolored.', async () => {
    const {boardId, refs: {s}} = await fresh('undo', [sticky('s', 100, 100, 'Note')]);
    await ev(alice, 'checkpoint');
    await ev(alice, 'translate', boardId, s, 400, 0);
    await ev(alice, 'checkpoint');
    await sleep(SETTLE);
    await ev(bob, 'set', s, ['data', 'style', 'color'], ':blue');
    await sleep(SETTLE);
    await ev(alice, 'undo');
    await sleep(SETTLE);
    const o = await observe([s]);
    const back = o.server[s].x === 100, kept = o.server[s].color === 'blue';
    return {ours: `server: back ${back}, Bob's color kept ${kept} (color ${o.server[s].color}); converged ${converged(o, s)}`, lost: !kept, severity: 'high', detail: o};
  });

  await scenario('undo', 'I recolor a note, someone moves it, I undo', 'Inverse diff of :style only: my color undone, their move kept.', async () => {
    const {boardId, refs: {s}} = await fresh('undo 2', [sticky('s', 100, 100, 'Note')]);
    await ev(alice, 'checkpoint');
    await ev(alice, 'set', s, ['data', 'style', 'color'], ':blue');
    await ev(alice, 'checkpoint');
    await sleep(SETTLE);
    await ev(bob, 'translate', boardId, s, 400, 0);
    await sleep(SETTLE);
    await ev(alice, 'undo');
    await sleep(SETTLE);
    const o = await observe([s]);
    const undone = o.server[s].color === 'yellow', kept = o.server[s].x === 500;
    return {ours: `server: my color undone ${undone}, Bob's move kept ${kept} (x ${o.server[s].x})`, lost: !kept, severity: 'high', detail: o};
  });

  await scenario('undo', 'I change a note, someone resizes it, I undo', 'Inverse diff of my change only: their size kept.', async () => {
    const {refs: {s}} = await fresh('undo 3', [sticky('s', 100, 100, 'Note')]);
    await ev(alice, 'checkpoint');
    await ev(alice, 'set', s, ['data', 'style', 'color'], ':green');
    await ev(alice, 'checkpoint');
    await sleep(SETTLE);
    await ev(bob, 'set', s, ['data', 'rect', 'width'], 380);
    await sleep(SETTLE);
    await ev(alice, 'undo');
    await sleep(SETTLE);
    const o = await observe([s]);
    return {ours: `server: width ${o.server[s].w} (Bob's 380 kept: ${o.server[s].w === 380}), color ${o.server[s].color}`, lost: o.server[s].w !== 380, severity: 'high', detail: o};
  });
} finally {
  await browser.close();
}

// ---------------------------------------------------------------------------

mkdirSync('target/server-tests', {recursive: true});
writeFileSync(`target/server-tests/collab-audit-${label}.json`, JSON.stringify(results, null, 1));
console.log(`\n| area | scenario | ours (${label}) | lost |`);
console.log('|---|---|---|---|');
for (const r of results) console.log(`| ${r.area} | ${r.name} | ${String(r.ours).replace(/\|/g, '/')} | ${r.lost === null ? '?' : r.lost ? 'yes' : 'no'} |`);
const broken = results.filter(r => r.lost === null).length;
console.log(`\n${results.length} scenarios, ${results.filter(r => r.lost).length} lose something, ${broken} could not run`);
