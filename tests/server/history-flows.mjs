// The time machine end to end on a real server: look back at a board that was
// edited, restore an old version, copy one into a new board, replay forward,
// and show the current state beside a past one.
//
//   BOARDS_URL=http://localhost:8397 node tests/server/history-flows.mjs
import {BASE, api, assert, login, objects, ready, run, step, waitFor} from './lib.mjs';

await run('history flows', async browser => {
  const alice = await login(browser, 'Alice');
  const {page} = alice;
  const boardId = await page.evaluate(() => window.__boards.selectedId());
  const {token} = await api(page, 'account.create-api-token', {name: 'history flows'});
  const mcp = async (name, args) => {
    const res = await fetch(`${BASE}/mcp`, {method: 'POST',
      headers: {'content-type': 'application/json', authorization: `Bearer ${token}`},
      body: JSON.stringify({jsonrpc: '2.0', id: 1, method: 'tools/call', params: {name, arguments: args}})});
    const body = await res.json();
    assert.ok(!body.result?.isError, JSON.stringify(body));
    return body.result;
  };
  const live = async () => (await objects(page)).filter(o => !o.deleted).map(o => o.text).sort();
  const settle = ms => new Promise(r => setTimeout(r, ms));

  // Four changes: Alpha, Beta, Alpha edited, Beta deleted.
  await mcp('add_objects', {board_id: boardId, objects: [{type: 'sticky', x: 100, y: 100, text: 'Alpha'}]});
  await settle(200);
  await mcp('add_objects', {board_id: boardId, objects: [{type: 'sticky', x: 400, y: 100, text: 'Beta'}]});
  await waitFor(async () => (await live()).length === 2, {message: 'two notes'});
  const alpha = (await objects(page)).find(o => o.text === 'Alpha').id;
  const beta = (await objects(page)).find(o => o.text === 'Beta').id;
  await settle(200);
  await mcp('update_objects', {board_id: boardId, objects: [{id: alpha, text: 'Alpha two'}]});
  await settle(200);
  await mcp('delete_objects', {board_id: boardId, ids: [beta]});
  await waitFor(async () => (await live()).join() === 'Alpha two', {message: 'the board as it ends'});

  // The history session of the pane, through the app's own state.
  const session = () => page.evaluate(() => {
    const c = $CLJS.cljs.core, kw = (n, ns) => ns ? c.keyword(ns, n) : c.keyword(n);
    const db = c.deref($CLJS.uni.flow.app_db);
    const sessions = c.get(db, kw('sessions', 'board.history.state'));
    const pane = c.first(c.keys(sessions));
    if (pane == null) return null;
    const snapshot = $CLJS.uni.flow.sub(db, kw('selected-snapshot', 'board.history.state'), pane);
    const texts = snapshot == null ? [] : c.into_array(c.map(o => c.pr_str(c.get_in(o, c.vector(kw('data'), kw('content')))), c.filter(o => !c.get(o, kw('deleted')), c.vals(snapshot))));
    return {pane: c.pr_str(pane), selected: c.get(c.get(sessions, pane), kw('selected')),
            reverse: c.get(c.get(sessions, pane), kw('reverse?')),
            changes: c.count(c.get(c.get(sessions, pane), kw('entries'))), texts};
  });
  const has = (texts, word) => texts.some(t => t.includes(word));
  const step_ = async button => { await button.click(); await settle(400); };
  const prev = () => page.locator('[aria-label="Previous step"]');
  const next = () => page.locator('[aria-label="Next step"]');
  await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
  if (process.env.DEBUG_LOG) console.log(JSON.stringify((await api(page, 'items.list-log', {'item-id': boardId, limit: 50})).map(e => ({k: e.ktag, t: e.type, id: String(e['item-id']).slice(0, 4), del: e.item?.deleted, before: e.before === undefined ? 'undef' : e.before === null ? 'null' : (e.before.deleted ? 'deleted' : 'live'), text: JSON.stringify(e.item?.data?.content ?? '').slice(0, 30)}))));

  await step('looking back: each change shows the board as it was', async () => {
    await page.locator('[aria-label="Time machine"]').click();
    await page.locator('[data-wc="history-timeline"] [data-wc="history-segment"]').first().waitFor();
    let s = await session();
    assert.equal(s.reverse, true);
    assert.ok(s.changes >= 4, `${s.changes} changes`);
    assert.ok(has(s.texts, 'Alpha two') && !has(s.texts, 'Beta'), `newest: ${s.texts}`);
    // Back one change: Beta is deleted again, so it is back.
    await step_(prev());
    s = await session();
    assert.ok(has(s.texts, 'Beta') && has(s.texts, 'Alpha two'), `before the delete: ${s.texts}`);
    // Back another: Alpha is as it was added.
    await step_(prev());
    s = await session();
    assert.ok(has(s.texts, 'Beta') && has(s.texts, 'Alpha') && !has(s.texts, 'Alpha two'), `before the edit: ${s.texts}`);
    // And before Beta was added.
    await step_(prev());
    s = await session();
    assert.ok(has(s.texts, 'Alpha') && !has(s.texts, 'Beta'), `before Beta: ${s.texts}`);
  });

  await step('the current state shows beside a past one', async () => {
    await page.locator('[aria-label="Show current state"]').click();
    await settle(500);
    const shown = await page.evaluate(() => {
      const c = $CLJS.cljs.core, kw = (n, ns) => ns ? c.keyword(ns, n) : c.keyword(n);
      const db = c.deref($CLJS.uni.flow.app_db);
      const sessions = c.get(db, kw('sessions', 'board.history.state'));
      return c.get(c.get(sessions, c.first(c.keys(sessions))), kw('show-current?'));
    });
    assert.equal(shown, true);
    await page.screenshot({path: 'target/server-tests/history-ghost.png'}).catch(() => {});
    await page.locator('[aria-label="Hide current state"]').click();
  });

  await step('restore: the board is as the selected change had it, in one undo step', async () => {
    // The change with both notes, Alpha not yet edited.
    await step_(next());
    const s = await session();
    assert.ok(has(s.texts, 'Beta') && has(s.texts, 'Alpha') && !has(s.texts, 'Alpha two'), `selected: ${s.texts}`);
    await page.locator('[aria-label="Restore this version of the board"]').click();
    await page.locator('[data-wc="history-timeline"]').waitFor({state: 'detached'});
    await waitFor(async () => (await live()).join() === 'Alpha,Beta', {message: `restored: ${await live()}`});
    // Undo brings the later state back.
    await page.keyboard.press('ControlOrMeta+z');
    await waitFor(async () => (await live()).join() === 'Alpha two', {message: `undone: ${await live()}`});
  });

  await step('replaying forward from the first change', async () => {
    // Opens and closes a session to learn the pane, then replays.
    await page.locator('[aria-label="Time machine"]').click();
    await page.locator('[data-wc="history-timeline"] [data-wc="history-segment"]').first().waitFor();
    await page.evaluate(() => {
      const c = $CLJS.cljs.core, kw = (n, ns) => ns ? c.keyword(ns, n) : c.keyword(n);
      window.__pane = c.first(c.keys(c.get(c.deref($CLJS.uni.flow.app_db), kw('sessions', 'board.history.state'))));
    });
    await page.locator('[aria-label="Close"]').click();
    await page.evaluate(() => {
      const c = $CLJS.cljs.core, kw = (n, ns) => ns ? c.keyword(ns, n) : c.keyword(n);
      $CLJS.uni.flow.dispatch_sync(kw('enter-history-mode', 'board.history.state'), window.__pane, kw('reverse?'), false);
    });
    await settle(1000);
    let s = await session();
    assert.equal(s.reverse, false);
    assert.deepEqual(s.texts, [], 'the first change is the board\'s own: no objects yet');
    // Stepping on: Alpha appears first, then Beta, then Alpha is edited.
    const seen = [];
    for (let i = 0; i < 12 && !(await next().isDisabled()); i++) {
      await step_(next());
      s = await session();
      const now = `${has(s.texts, 'Alpha two') ? 'Alpha two' : has(s.texts, 'Alpha') ? 'Alpha' : ''}${has(s.texts, 'Beta') ? '+Beta' : ''}`;
      if (seen[seen.length - 1] !== now) seen.push(now);
    }
    assert.deepEqual(seen.slice(0, 4), ['Alpha', 'Alpha+Beta', 'Alpha two+Beta', 'Alpha two'], seen.join(' | '));
    await page.locator('[aria-label="Close"]').click();
  });

  await step('copy: a new board of the selected change', async () => {
    const boards = async () => (await page.evaluate(() => window.__boards.tree())).filter(i => i.type === 'file').length;
    const before = await boards();
    await page.locator('[aria-label="Time machine"]').click();
    await page.locator('[data-wc="history-timeline"] [data-wc="history-segment"]').first().waitFor();
    // Back to the version with both notes and Alpha unedited.
    for (let i = 0; i < 15; i++) {
      const s = await session();
      if (has(s.texts, 'Beta') && has(s.texts, 'Alpha') && !has(s.texts, 'Alpha two')) break;
      await step_(prev());
    }
    await page.locator('[aria-label="Make a new board of this version"]').click();
    await waitFor(async () => (await boards()) === before + 1, {message: 'a new board'});
    await waitFor(async () => (await page.evaluate(() => window.__boards.selectedId())) !== boardId, {message: 'opened the copy'});
    await waitFor(async () => (await live()).join() === 'Alpha,Beta', {message: `the copy: ${await live()}`});
  });

  // A doc's history is the log of its blocks: looking back puts the doc as it was.
  await step('a doc: looking back shows it as it was, and restoring brings that back', async () => {
    const workspaceId = await page.evaluate(() => window.__boards.workspaceId());
    const doc = (await mcp('create_doc', {workspace_id: workspaceId, title: 'Hist doc', blocks: ['First paragraph']})).structuredContent.id;
    await settle(200);
    await mcp('update_doc', {doc_id: doc, blocks: [{tag: 'h2', text: 'Added later'}], append: true});
    await settle(200);
    await mcp('update_doc', {doc_id: doc, title: 'Hist doc renamed'});
    const ALPHABET = '123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz';
    let n = BigInt('0x' + doc.replace(/-/g, ''));
    let short = '';
    while (n > 0n) { short = ALPHABET[Number(n % 58n)] + short; n /= 58n; }
    await page.goto(`${BASE}/hist-doc-renamed-${short}`);
    await ready(page);
    await page.locator('[data-wc=page-viewport] [data-block-id]', {hasText: 'Added later'}).waitFor();
    await page.locator('[aria-label="Version history"]').click();
    await page.locator('[data-wc="history-timeline"] [data-wc="history-segment"]').first().waitFor();
    const shown = async () => (await page.locator('[data-wc=editor-page-history]').innerText().catch(() => ''));
    await waitFor(async () => (await shown()).includes('Added later'), {message: 'the newest change shows the doc as it is'});
    let seen = await shown();
    assert.ok(seen.includes('Hist doc renamed'), seen);
    // Back until the added heading is gone: the doc as it was, with its first paragraph.
    for (let i = 0; i < 15 && (await shown()).includes('Added later'); i++) await step_(prev());
    seen = await shown();
    assert.ok(!seen.includes('Added later') && seen.includes('First paragraph'), `before the heading: ${seen}`);
    // Restoring that change makes the doc as it was.
    await page.getByRole('button', {name: /Restore/}).first().click();
    await waitFor(async () => !(await page.locator('[data-wc=page-viewport]').innerText()).includes('Added later'), {message: 'the restored doc'});
    const docTexts = async () => (await mcp('get_doc', {doc_id: doc})).structuredContent.blocks.map(b => b.text);
    await waitFor(async () => !(await docTexts()).includes('Added later'), {message: 'the restored doc on the server'});
    assert.ok((await docTexts()).includes('First paragraph'));
  });
});
