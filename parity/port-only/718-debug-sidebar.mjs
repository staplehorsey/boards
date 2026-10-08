import {strict as assert} from 'node:assert';
// The debug sidebar (staff and developers): off for everyone else, opened by its command's shortcut,
// with the Objects, Settings, Move and Multiplayer tabs and the Viewport section's snapping switches.
// Original: board.debug.views.sidebar and its tabs (main.js:496441).
const evaluate = (page, f, ...args) => page.evaluate(f, ...args);
const presence = page => page.evaluate(() => {
  const c = $CLJS.cljs.core, flow = $CLJS.uni.flow, kw = (n, ns) => c.keyword(ns, n);
  const db = c.deref(flow.app_db);
  const id = flow.sub(db, kw('item-id', 'items.state.select'));
  const users = c.get_in(db, c.vector(kw('mp', 'board.multiplayer.state'), id));
  const entries = users == null ? [] : c.into_array(c.seq(users) || c.list());
  return entries.map(e => ({connection: c.key(e), moving: c.get(c.val(e), kw('moving')) != null,
                            pos: c.clj__GT_js(c.get(c.val(e), kw('pos')))}));
});
const aside = page => page.locator('[data-wc="debug-sidebar"]');
const tab = (page, name) => aside(page).getByRole('button', {name, exact: true}).first();

export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await settle();
    // Not for everyone: the shortcut does nothing.
    await page.keyboard.press('Control+Shift+F12');
    await settle();
    assert.equal(await aside(page).count(), 0, 'closed without the feature');

    await page.evaluate(() => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow;
      c.swap_BANG_(flow.app_db, c.assoc_in, c.vector(c.keyword('user'), c.keyword('features'), c.keyword('debug')), true);
    });
    await settle();
    await page.keyboard.press('Control+Shift+F12');
    await settle();
    assert.equal(await aside(page).count(), 1, 'the shortcut opens it');
    assert.match(await aside(page).innerText(), /Boards Sidebar Debugger/);
    await checkpoint('objects');

    // Objects: nothing selected, the health check; everything selected, a card each.
    assert.match(await aside(page).innerText(), /Health Check[\s\S]*No orphaned children[\s\S]*No children cycles/i);
    await aside(page).getByRole('button', {name: 'Everything', exact: true}).click();
    await settle();
    assert.match(await aside(page).innerText(), /\d+ selected/);
    assert.ok(!/0 selected/.test(await aside(page).innerText()), 'the objects are selected');
    await aside(page).getByTitle('Unselect', {exact: true}).click();
    await settle();
    assert.match(await aside(page).innerText(), /0 selected/);

    // Settings: a checkbox writes the local config.
    await tab(page, 'Settings').click();
    await settle();
    await aside(page).getByLabel('Show pane debug info').click();
    await settle();
    assert.match(await page.evaluate(() => localStorage.getItem('UNICONF')), /:pane \{:debug\? true\}/);
    await aside(page).getByLabel('Show pane debug info').click();
    await checkpoint('settings');

    // Move: fake users move the board's objects, and Reset takes them away.
    await tab(page, 'Move').click();
    await settle();
    assert.match(await aside(page).innerText(), /Simulating 0 users moving 0 objects/);
    await aside(page).getByRole('button', {name: 'Go', exact: true}).click();
    await settle();
    assert.match(await aside(page).innerText(), /Simulating 2 users moving 3 objects|Simulating \d users moving [1-3] objects/);
    let users = await presence(page);
    assert.ok(users.length >= 1 && users.every(u => u.moving), 'fake users that move: ' + JSON.stringify(users));
    await aside(page).getByLabel('Animate').click();
    await page.waitForTimeout(400);
    await checkpoint('move');
    await aside(page).getByRole('button', {name: 'Reset', exact: true}).click();
    await settle();
    assert.match(await aside(page).innerText(), /Simulating 0 users moving 0 objects/);
    assert.equal((await presence(page)).length, 0, 'the fake users are gone');

    // Multiplayer: a fake pointer.
    await tab(page, 'Multiplayer').click();
    await settle();
    await aside(page).getByRole('button', {name: 'Add fake MP pointer', exact: true}).click();
    await settle();
    assert.match(await aside(page).innerText(), /Pointers \(1\)/i);
    assert.equal((await presence(page)).length, 1);
    await checkpoint('multiplayer');
    await aside(page).getByRole('button', {name: 'Remove fake MP pointer', exact: true}).click();
    await settle();
    assert.match(await aside(page).innerText(), /Pointers \(0\)/i);

    // Snapping: with the alignment switch on, dragging an object shows every alignment line.
    await aside(page).getByLabel('Alignment').click();
    await page.mouse.move(420, 380);
    await page.mouse.down();
    await page.mouse.move(430, 390, {steps: 3});
    await page.mouse.move(440, 400, {steps: 3});
    await settle();
    const lines = await page.locator('svg line[stroke="oklch(65% 0.136676 249)"]').count();
    assert.ok(lines > 0, 'alignment lines while moving');
    await checkpoint('snapping');
    await page.mouse.up();
    await aside(page).getByLabel('Alignment').click();

    // Closing.
    await aside(page).getByTitle('Close debug sidebar', {exact: true}).click();
    await settle();
    assert.equal(await aside(page).count(), 0);
  }
};
