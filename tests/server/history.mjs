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
  });

  await step('moving, editing and deleting a sticky log updated and deleted, each with the version before', async () => {
    await mcp('add_objects', {board_id: boardId, objects: [{type: 'sticky', x: 700, y: 100, text: 'Mover'}]});
    const mover = await waitFor(async () => (await objects(page)).find(o => o.text === 'Mover'), {message: 'the sticky'});
    await mcp('update_objects', {board_id: boardId, objects: [{id: mover.id, x: 900}]});
    await mcp('update_objects', {board_id: boardId, objects: [{id: mover.id, text: 'Moved and edited'}]});
    await mcp('delete_objects', {board_id: boardId, ids: [mover.id]});
    const log = (await api(page, 'items.list-log', {'item-id': boardId, 'forward?': true, limit: 500}))
      .filter(e => e['item-id'] === mover.id);
    assert.deepEqual(log.map(e => e.type), ['created', 'updated', 'updated', 'deleted']);
    assert.equal(log[0].before, null);
    // Each entry's before is the version the entry before it left.
    for (let i = 1; i < log.length; i++) {
      assert.equal(log[i].before.stag, log[i - 1].ktag, `entry ${i}: the previous version`);
      assert.equal(log[i].before.data, log[i - 1].item.data, `entry ${i}: its data`);
    }
    // The data differ the way the edits did: the x, then the text, then the tombstone.
    assert.notEqual(log[1].item.data, log[0].item.data);
    assert.ok(log[1].item.data.includes('900'), 'the move');
    assert.ok(log[2].item.data.includes('Moved and edited'), 'the edit');
    assert.ok(!log[1].item.data.includes('Moved and edited'));
    assert.ok(log[3].item.deleted, 'the delete marks the item');
    assert.equal(log[3].before.deleted, null);
    // Newest first lists the same entries the other way.
    const newest = (await api(page, 'items.list-log', {'item-id': boardId, limit: 500})).filter(e => e['item-id'] === mover.id);
    assert.deepEqual(newest.map(e => e.ktag), log.map(e => e.ktag).reverse());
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
    await page.locator('[data-wc="history-timeline"] [data-wc="history-segment"]').first().waitFor();
    const prev = page.locator('[aria-label="Previous step"]');
    const next = page.locator('[aria-label="Next step"]');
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

  // Changes whose versions the app can't read (data an older server wrote: a sort key
  // `"~:y/srv1/"` read as a keyword, which a sorted map can't compare with the others).
  const unreadable = '["^ ","~:nodes",["~#AVLMap",["^ ","FZ/srv1/","a","~:y/srv1/","b"]]]';
  const openTimeMachine = () => page.locator('[aria-label="Time machine"]').click();
  const closeTimeMachine = async () => {
    await page.locator('[aria-label="Close"]').click();
    await page.locator('[data-wc="history-timeline"]').waitFor({state: 'detached'});
  };

  await step('a version the app can\'t read is left out; the rest of the history shows', async () => {
    let altered = 0;
    await page.route('**/api/items.list-log', async route => {
      const res = await route.fetch();
      const body = await res.json();
      for (const entry of body.slice(0, 2)) if (entry.item) { entry.item.data = unreadable; altered++; }
      await route.fulfill({response: res, json: body});
    });
    try {
      await openTimeMachine();
      await page.locator('[data-wc="history-timeline"] [data-wc="history-segment"]').first().waitFor({timeout: 10000});
      assert.ok(altered > 0, 'the log was altered');
      assert.equal(await page.locator('[data-wc="history-unavailable"]').count(), 0);
      assert.equal(await page.locator('[data-wc="time-machine-history-progress"]').getAttribute('aria-busy'), 'false', 'done loading');
      await closeTimeMachine();
    } finally {
      await page.unroute('**/api/items.list-log');
    }
  });

  await step('a history that can\'t be loaded says so, not loading for ever, and can be tried again', async () => {
    await page.route('**/api/items.list-log', route => route.fulfill({status: 500, json: {error: 'internal', message: 'boom'}}));
    try {
      await openTimeMachine();
      const notice = page.locator('[data-wc="history-unavailable"]');
      await notice.waitFor({timeout: 10000});
      assert.equal(await page.locator('[data-wc="time-machine-history-progress"]').getAttribute('aria-busy'), 'false', 'not loading');
    } finally {
      await page.unroute('**/api/items.list-log');
    }
    await page.getByRole('button', {name: 'Try again'}).click();
    await page.locator('[data-wc="history-timeline"] [data-wc="history-segment"]').first().waitFor({timeout: 10000});
    assert.equal(await page.locator('[data-wc="history-unavailable"]').count(), 0);
    await closeTimeMachine();
  });
});
