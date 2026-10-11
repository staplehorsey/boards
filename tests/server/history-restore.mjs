// Restoring from the time machine draws what comes back, at once: for the
// person restoring and for someone watching, after a reload, and when the
// restore is undone and redone. Objects of every kind (written by an agent,
// so their first versions have no drawing of their own, and typed and pasted
// in the app), a whole earlier version and one deleted object after someone
// else's edits; and a doc's deleted paragraph.
// Each check compares the board's canvas with how it looked before: the store
// can have an object that the canvas does not draw.
//
//   BOARDS_URL=http://localhost:8913 node tests/server/history-restore.mjs
import {BASE, api, assert, editing, login, objects, ready, run, step, tool, waitFor} from './lib.mjs';
import {decode, diff, encode} from '../../parity/lib/png.mjs';
import {mkdir, writeFile} from 'node:fs/promises';

const OUT = 'target/server-tests/history-restore';
await mkdir(OUT, {recursive: true});

// A 48x48 png of one colour, for an image object.
const png = () => {
  const width = 48, height = 48, data = Buffer.alloc(width * height * 4);
  for (let i = 0; i < data.length; i += 4) { data[i] = 220; data[i + 1] = 60; data[i + 2] = 40; data[i + 3] = 255; }
  return encode({width, height, data}).toString('base64');
};

await run('history restore', async browser => {
  const alice = await login(browser, 'Alice');
  const {page} = alice;
  const boardId = await page.evaluate(() => window.__boards.selectedId());
  const workspaceId = await page.evaluate(() => window.__boards.workspaceId());
  const {token} = await api(page, 'account.create-api-token', {name: 'history restore'});
  const mcp = async (name, args) => {
    const res = await fetch(`${BASE}/mcp`, {method: 'POST',
      headers: {'content-type': 'application/json', authorization: `Bearer ${token}`},
      body: JSON.stringify({jsonrpc: '2.0', id: 1, method: 'tools/call', params: {name, arguments: args}})});
    const body = await res.json();
    assert.ok(!body.result?.isError, JSON.stringify(body));
    return body.result;
  };
  const {['invite-url']: inviteUrl} = await api(page, 'workspace.invite', {'workspace-id': workspaceId, email: 'bob@test.dev'});
  const bob = await login(browser, 'Bob', new URL(inviteUrl).pathname);
  await waitFor(async () => (await bob.page.evaluate(() => window.__boards.selectedId())) === boardId, {message: 'Bob on the board'});
  // (Alice keeps the sidebar: a reload opens it again.)
  await bob.page.getByRole("button", {name: "Close sidebar", exact: true}).click().catch(() => {});

  const live = async p => (await objects(p)).filter(o => !o.deleted);
  const saved = p => waitFor(() => p.evaluate(() => !window.__boards.saving()), {message: 'changes written'});
  // The board's canvas, with nothing selected and the pointer off it.
  const canvas = async p => {
    await p.mouse.move(5, 300);
    return decode(await p.locator('[data-wc="board-canvas"]').first().screenshot());
  };
  // The canvas once two shots in a row are the same (a change draws on a later frame).
  const steady = async p => {
    let last = await canvas(p), now;
    await waitFor(async () => {
      now = await canvas(p);
      const same = diff(now, last, 0).score === 1;
      last = now;
      return same;
    }, {message: 'a steady canvas'});
    return now;
  };
  const calm = async p => {
    await p.keyboard.press('Escape');
    await p.keyboard.press('Escape');
  };
  const reload = async () => {
    await saved(page);
    await page.reload();
    await ready(page);
  };
  // How much of the canvas is the image's red.
  const reds = ({data}) => {
    let n = 0;
    for (let i = 0; i < data.length; i += 4)
      if (Math.abs(data[i] - 220) < 12 && Math.abs(data[i + 1] - 60) < 12 && Math.abs(data[i + 2] - 40) < 12) n++;
    return n;
  };
  // Everything on the board deleted (by the agent, at once): gone from each canvas too, though
  // a deletion from the server takes the objects out of the render copy rather than marking them.
  const deleteAll = async () => {
    await mcp('delete_objects', {board_id: boardId, ids: (await live(page)).map(o => o.id)});
    await waitFor(async () => (await live(page)).length === 0, {message: 'all deleted'});
    await saved(page);
    for (const p of [page, bob.page])
      await waitFor(async () => reds(await canvas(p)) === 0, {message: 'the image gone from the canvas'});
  };
  // Waits until the canvas looks as `expected` did.
  const looks = async (p, expected, label) => {
    let last;
    try {
      await waitFor(async () => (last = diff(await canvas(p), expected)).score > 0.997, {message: label, timeout: 8000});
    } catch (e) {
      const name = label.replace(/\W+/g, '-');
      await writeFile(`${OUT}/${name}-diff.png`, encode(last.image));
      await writeFile(`${OUT}/${name}-now.png`, encode(await canvas(p)));
      await writeFile(`${OUT}/${name}-expected.png`, encode(expected));
      await p.screenshot({path: `${OUT}/${name}-page.png`});
      throw new Error(`${e.message}: ${(100 * last.score).toFixed(2)}% of the canvas as expected (${OUT}/${name}-*.png)`);
    }
  };

  // The history session of the pane: the live objects of the selected change.
  const snapshot = () => page.evaluate(() => {
    const c = $CLJS.cljs.core, kw = (n, ns) => ns ? c.keyword(ns, n) : c.keyword(n);
    const db = c.deref($CLJS.uni.flow.app_db);
    const pane = c.first(c.keys(c.get(db, kw('sessions', 'board.history.state'))));
    if (pane == null) return null;
    const s = $CLJS.uni.flow.sub(db, kw('selected-snapshot', 'board.history.state'), pane);
    return s == null ? [] : c.into_array(c.map(o => String(c.get(o, kw('item-id'))), c.remove(o => c.get(o, kw('deleted')), c.vals(s))));
  });
  const openHistory = async () => {
    await page.locator('[aria-label="Time machine"]').click();
    await page.locator('[data-wc="history-timeline"] [data-wc="history-segment"]').first().waitFor();
    await waitFor(async () => (await selected()) != null, {message: 'the log'});
  };
  // Steps back until the selected change is the one `want` (its live object ids) says.
  const selected = () => page.evaluate(() => {
    const c = $CLJS.cljs.core, kw = (n, ns) => ns ? c.keyword(ns, n) : c.keyword(n);
    const sessions = c.get(c.deref($CLJS.uni.flow.app_db), kw('sessions', 'board.history.state'));
    return c.get(c.get(sessions, c.first(c.keys(sessions))), kw('selected'));
  });
  // Selects the newest change whose live objects are `ids` (with `oldest`, the oldest), as the
  // timeline would.
  const back = async (ids, label, {oldest = false} = {}) => {
    const ktag = await page.evaluate(([want, oldest]) => {
      const c = $CLJS.cljs.core, kw = (n, ns) => ns ? c.keyword(ns, n) : c.keyword(n), flow = $CLJS.uni.flow;
      const pane = c.first(c.keys(c.get(c.deref(flow.app_db), kw('sessions', 'board.history.state'))));
      const session = () => c.get(c.get(c.deref(flow.app_db), kw('sessions', 'board.history.state')), pane);
      const ktags = c.into_array(c.map(e => c.get(e, kw('ktag')), c.get(session(), kw('entries'))));
      if (!oldest) ktags.reverse();
      const has = ktag => {
        flow.dispatch_sync(kw('select-change', 'board.history.state'), pane, ktag);
        const s = flow.sub(c.deref(flow.app_db), kw('selected-snapshot', 'board.history.state'), pane);
        return c.into_array(c.map(o => String(c.get(o, kw('item-id'))), c.remove(o => c.get(o, kw('deleted')), c.vals(s)))).sort().join() === want;
      };
      const found = ktags.find(has) ?? null;
      if (found != null) flow.dispatch_sync(kw('select-change', 'board.history.state'), pane, found);
      return found;
    }, [[...ids].sort().join(), oldest]);
    assert.ok(ktag != null, `no change with ${label}`);
  };
  const restore = async () => {
    await page.locator('[aria-label="Restore this version of the board"]').click();
    await page.locator('[data-wc="history-timeline"]').waitFor({state: 'detached'});
  };

  let all, agents, emptyA, emptyB, fullA, fullB;

  await step('objects of every kind, drawn', async () => {
    await mcp('add_objects', {board_id: boardId, objects: [
      {type: 'sticky', ref: 's', x: 80, y: 80, text: 'Sticky'},
      {type: 'shape', ref: 'r', shape: 'rect', x: 380, y: 80, width: 160, height: 100, text: 'Shape'},
      {type: 'connector', from: 's', to: 'r'},
      {type: 'text', x: 620, y: 80, text: 'Some text'},
      {type: 'frame', ref: 'f', x: 80, y: 360, width: 300, height: 220, text: 'Frame'},
      {type: 'sticky', x: 120, y: 400, text: 'In frame', parent: 'f'},
      {type: 'section', x: 440, y: 360, width: 260, height: 200, text: 'Section'},
      {type: 'mindmap', x: 760, y: 420, text: 'Map', children: [{text: 'One'}, {text: 'Two'}]},
      {type: 'image', x: 820, y: 80, data_base64: png(), file_name: 'red.png'},
      {type: 'shape', shape: 'ellipse', x: 1000, y: 260, width: 120, height: 80}
    ]});
    await waitFor(async () => (await live(page)).length >= 10, {message: 'the agent\'s objects'});
    agents = (await live(page)).map(o => o.id);
    // A note typed here and a table pasted here.
    await tool(page, 'Sticky note');
    await page.mouse.click(1000, 420);
    await editing(page);
    await page.keyboard.type('Typed');
    await calm(page);
    await page.mouse.click(640, 640);
    await page.evaluate(() => {
      const dt = new DataTransfer();
      dt.setData('text/plain', 'Name\tRole\nAda\tEngineer');
      window.dispatchEvent(new ClipboardEvent('paste', {clipboardData: dt, bubbles: true, cancelable: true}));
    });
    await waitFor(async () => (await live(page)).some(o => o.type === 'fresh-table'), {message: 'the table'});
    await calm(page);
    await waitFor(async () => { const l = await live(page); return l.length >= 14 && l.every(o => o.rendered); }, {message: 'all drawn'});
    await saved(page);
    all = (await live(page)).map(o => o.id).sort();
    await waitFor(async () => (await live(bob.page)).length === all.length && (await live(bob.page)).every(o => o.rendered),
      {message: 'Bob has them all'});
    // Each canvas, steady, as a reload shows it (where the board is scrolled to on loading).
    await reload();
    fullA = await steady(page);
    await looks(page, fullA, 'steady');
    fullB = await steady(bob.page);
    await looks(bob.page, fullB, 'steady for Bob');
    assert.ok(reds(fullA) > 500 && reds(fullB) > 500, 'the image drawn');
    const kinds = new Set((await live(page)).map(o => o.type));
    // (An image is an attachment; a section is a frame.)
    for (const k of ['simple-note', 'shape', 'connector', 'text', 'frame', 'mindmap', 'attachment', 'fresh-table'])
      assert.ok(kinds.has(k), `${k} among ${[...kinds]}`);
  });

  await step('restoring a whole earlier version: everything deleted comes back, drawn', async () => {
    await deleteAll();
    await waitFor(async () => (await live(bob.page)).length === 0, {message: 'all deleted for Bob'});
    emptyA = await steady(page);
    emptyB = await steady(bob.page);
    await openHistory();
    await back(all, 'every object');
    await restore();
    await waitFor(async () => (await live(page)).map(o => o.id).sort().join() === all.join(), {message: 'restored in the store'});
    await looks(page, fullA, 'restored');
    await looks(bob.page, fullB, 'restored for Bob');
  });

  await step('after a reload too', async () => {
    await reload();
    await waitFor(async () => (await live(page)).length === all.length, {message: 'loaded'});
    await looks(page, fullA, 'reloaded');
  });

  await step('undoing the restore deletes them again; redoing brings them back drawn', async () => {
    // (After the reload the undo history is gone: restore once more to undo it.)
    await deleteAll();
    await looks(page, emptyA, 'deleted again');
    await openHistory();
    await back(all, 'every object');
    await restore();
    await looks(page, fullA, 'restored again');
    await page.keyboard.press('ControlOrMeta+z');
    await waitFor(async () => (await live(page)).length === 0, {message: 'undone'});
    await looks(page, emptyA, 'undone');
    await looks(bob.page, emptyB, 'undone for Bob');
    await page.keyboard.press('ControlOrMeta+Shift+z');
    await waitFor(async () => (await live(page)).length === all.length, {message: 'redone'});
    await looks(page, fullA, 'redone');
    await looks(bob.page, fullB, 'redone for Bob');
  });

  await step('restoring one deleted object after someone else\'s edits', async () => {
    await saved(page);
    const sticky = (await live(page)).find(o => o.text === 'Sticky');
    const connector = (await live(page)).find(o => o.type === 'connector');
    await mcp('delete_objects', {board_id: boardId, ids: [sticky.id]});
    await waitFor(async () => !(await live(page)).some(o => o.id === sticky.id || o.id === connector.id), {message: 'the sticky and its connector gone'});
    await saved(page);
    // Bob adds a note of his own.
    await tool(bob.page, 'Sticky note');
    await bob.page.mouse.click(420, 560);
    await editing(bob.page);
    await bob.page.keyboard.type('Bob was here');
    await calm(bob.page);
    await waitFor(async () => (await live(page)).some(o => o.text === 'Bob was here'), {message: 'Bob\'s note for Alice'});
    await saved(bob.page);
    await openHistory();
    await back(all, 'the sticky before it went');
    await restore();
    await waitFor(async () => (await live(page)).map(o => o.id).sort().join() === all.join(), {message: 'the version restored'});
    await looks(page, fullA, 'one object restored');
    await looks(bob.page, fullB, 'one object restored for Bob');
    await page.keyboard.press('ControlOrMeta+z');
    await waitFor(async () => (await live(page)).some(o => o.text === 'Bob was here') && !(await live(page)).some(o => o.id === sticky.id),
      {message: 'the restore undone'});
  });

  await step('restoring and copying the agent\'s first version: drawn here, though it had no drawing', async () => {
    // The earliest change with all the agent's objects: as the agent wrote them, before this
    // app drew them (and wrote the drawing back).
    const rawest = () => back(agents, 'the agent\'s objects', {oldest: true});
    const drawn = async (p, label) => {
      await waitFor(async () => { const l = await live(p); return l.length > 0 && l.every(o => o.rendered); }, {message: `${label}: every object drawn`});
      await waitFor(async () => reds(await canvas(p)) > 500, {message: `${label}: the image on the canvas`});
    };
    await openHistory();
    await rawest();
    await restore();
    await waitFor(async () => (await live(page)).map(o => o.id).sort().join() === [...agents].sort().join(), {message: 'the agent\'s version'});
    await drawn(page, 'restored');
    await drawn(bob.page, 'restored for Bob');
    await saved(page);
    await openHistory();
    await rawest();
    await page.locator('[aria-label="Make a new board of this version"]').click();
    await waitFor(async () => (await page.evaluate(() => window.__boards.selectedId())) !== boardId, {message: 'the copy open'});
    await waitFor(async () => (await live(page)).length === agents.length, {message: 'the copy\'s objects'});
    await drawn(page, 'the copy');
  });

  await step('a doc: a deleted paragraph comes back', async () => {
    const doc = (await mcp('create_doc', {workspace_id: workspaceId, title: 'Restore doc', blocks: ['Keep me', 'Bring me back']})).structuredContent.id;
    await new Promise(r => setTimeout(r, 300));
    await mcp('update_doc', {doc_id: doc, blocks: ['Keep me']});
    const ALPHABET = '123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz';
    let n = BigInt('0x' + doc.replace(/-/g, '')), short = '';
    while (n > 0n) { short = ALPHABET[Number(n % 58n)] + short; n /= 58n; }
    await page.goto(`${BASE}/restore-doc-${short}`);
    await ready(page);
    const viewport = page.locator('[data-wc=page-viewport]');
    await viewport.locator('[data-block-id]', {hasText: 'Keep me'}).waitFor();
    assert.ok(!(await viewport.innerText()).includes('Bring me back'));
    await page.locator('[aria-label="Version history"]').click();
    await page.locator('[data-wc="history-timeline"] [data-wc="history-segment"]').first().waitFor();
    const shown = async () => (await page.locator('[data-wc=editor-page-history]').innerText().catch(() => ''));
    for (let i = 0; i < 15 && !(await shown()).includes('Bring me back'); i++) {
      await page.locator('[aria-label="Previous step"]').click();
      await new Promise(r => setTimeout(r, 300));
    }
    assert.ok((await shown()).includes('Bring me back'), await shown());
    await page.getByRole('button', {name: /Restore/}).first().click();
    await viewport.locator('[data-block-id]', {hasText: 'Bring me back'}).waitFor({timeout: 8000});
    const texts = async () => (await mcp('get_doc', {doc_id: doc})).structuredContent.blocks.map(b => b.text);
    await waitFor(async () => (await texts()).includes('Bring me back'), {message: 'on the server'});
    await page.reload();
    await ready(page);
    await viewport.locator('[data-block-id]', {hasText: 'Bring me back'}).waitFor({timeout: 8000});
  });
});
