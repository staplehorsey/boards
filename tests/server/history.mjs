// History mode (the time machine): the server keeps the log of a board's
// changes, items.list-log answers it newest first a page at a time, and the
// time machine's bar steps through the changes.
//
//   BOARDS_URL=http://localhost:8297 node tests/server/history.mjs
import {BASE, api, assert, email, login, objects, run, step, waitFor} from './lib.mjs';

await run('history', async browser => {
  const alice = await login(browser, 'Alice');
  const {page} = alice;
  const boardId = await page.evaluate(() => window.__boards.selectedId());
  const {token} = await api(page, 'account.create-api-token', {name: 'history'});
  const mcp = async (name, args) => {
    const res = await fetch(`${BASE}/mcp`, {method: 'POST',
      headers: {'content-type': 'application/json', authorization: `Bearer ${token}`},
      body: JSON.stringify({jsonrpc: '2.0', id: 1, method: 'tools/call', params: {name, arguments: args}})});
    const body = await res.json();
    assert.ok(!body.result?.isError, JSON.stringify(body));
  };
  for (const text of ['First', 'Second', 'Third']) {
    await mcp('add_objects', {board_id: boardId, objects: [{type: 'sticky', x: 100, y: 100, text}]});
    await new Promise(r => setTimeout(r, 150));
  }
  await waitFor(async () => (await objects(page)).length === 3, {message: 'three notes'});

  await step('items.list-log answers the board\'s changes newest first, in pages', async () => {
    const log = await api(page, 'items.list-log', {'item-id': boardId, limit: 500});
    assert.ok(log.length >= 3, `${log.length} changes`);
    const ktags = log.map(e => e.ktag);
    assert.deepEqual(ktags, [...ktags].sort((a, b) => b - a), 'newest first');
    assert.ok(log.every(e => e.item && e.time > 0 && e['user-id']));
    assert.ok(log.some(e => e.item['item-type'] === 'object'));
    const older = await api(page, 'items.list-log', {'item-id': boardId, 'before-ktag': ktags[1], limit: 1});
    assert.equal(older.length, 1);
    assert.equal(older[0].ktag, ktags[2]);
  });

  await step('entries say what happened: type, item-id, and the version before', async () => {
    const log = await api(page, 'items.list-log', {'item-id': boardId, limit: 500});
    const notes = log.filter(e => e.item['item-type'] === 'object');
    assert.equal(notes.length >= 3, true);
    // Each sticky was created once: no earlier version.
    for (const e of notes.filter(e => e.type === 'created')) {
      assert.equal(e.before, null);
      assert.equal(e['item-id'], e.item['item-id']);
    }
    assert.ok(notes.some(e => e.type === 'created'));
    // An edit has the version it replaced.
    const [first] = notes.filter(e => e.type === 'created').slice(-1);
    assert.ok(first.item.data, 'the item as saved');
    for (const e of log.filter(e => e.type === 'updated')) {
      assert.ok(e.before && e.before.stag < e.ktag, 'an update has an older version');
      assert.equal(e.before['item-id'], e['item-id']);
    }
  });

  await step('the log pages forward, oldest first, from a ktag', async () => {
    const all = await api(page, 'items.list-log', {'item-id': boardId, 'forward?': true, limit: 500});
    const ktags = all.map(e => e.ktag);
    assert.deepEqual(ktags, [...ktags].sort((a, b) => a - b), 'oldest first');
    const rest = await api(page, 'items.list-log', {'item-id': boardId, 'forward?': true, 'after-ktag': ktags[0], limit: 2});
    assert.deepEqual(rest.map(e => e.ktag), ktags.slice(1, 3));
  });

  await step('someone the board is not shared with can\'t read its history', async () => {
    const bob = await login(browser, 'Bob');
    await assert.rejects(api(bob.page, 'items.list-log', {'item-id': boardId}), /403/);
  });

  await step('the time machine loads the log and steps through the changes', async () => {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.locator('[aria-label="Time machine"]').click();
    await page.locator('[data-wc="history-timeline"] button').first().waitFor();
    const prev = page.locator('[aria-label="Previous change"]');
    const next = page.locator('[aria-label="Next change"]');
    assert.equal(await next.isDisabled(), true, 'the newest change is selected');
    let steps = 0;
    while (steps < 50) {
      // At the first change the button turns off, so a click then times out.
      if (!(await prev.click({timeout: 1500}).then(() => true, () => false))) break;
      steps++;
    }
    assert.ok(steps >= 3, `${steps} steps back`);
    assert.equal(await next.isDisabled(), false);
    await page.locator('[aria-label="Close"]').click();
    await page.locator('[data-wc="history-timeline"]').waitFor({state: 'detached'});
  });
});
