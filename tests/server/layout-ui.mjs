// The layout of the server's own surfaces in a small window (1024×640): the
// people on a board show as a stack of 24px avatars 22px apart, each but the
// last with the next one's ring cut out; the inbox is a root view of its own,
// its header in the titlebar row and its panel down the whole window beside
// the open notification's board (which shrinks to fit, its titlebar inside
// the window, its toolbar clear of the inbox); with nothing open, the main
// area shows the empty state. Original: aei/Qdi (the stack), the :inbox and
// :notification root views with Wmi, ini, uIi (the inbox).
//
//   BOARDS_URL=http://localhost:8904 node tests/server/layout-ui.mjs
import {api, assert, login, run, step, waitFor} from './lib.mjs';

const U = Symbol('uuid');
const uuid = id => ({[U]: id});
const enc = v => {
  if (v === null || v === undefined) return null;
  if (typeof v === 'string') return v.startsWith(':') ? `~${v}` : v;
  if (v[U]) return `~u${v[U]}`;
  if (Array.isArray(v)) return v.map(enc);
  if (typeof v === 'object') return ['^ ', ...Object.entries(v).flatMap(([k, x]) => [`~:${k}`, enc(x)])];
  return v;
};
const write = (page, workspaceId, items) =>
  api(page, 'items.sync', {'workspace-id': workspaceId, since: 0,
    items: items.map(i => ({'deleted': false, title: '', ...i, data: JSON.stringify(enc(i.data))}))});

const box = (page, selector) => page.locator(selector).first().evaluate(e => {
  const r = e.getBoundingClientRect();
  return {x: r.x, y: r.y, w: r.width, h: r.height, right: r.right, bottom: r.bottom};
});

await run('layout-ui', async browser => {
  const alice = await login(browser, 'Alice');
  const page = alice.page;
  await page.setViewportSize({width: 1024, height: 640});
  const workspaceId = await page.evaluate(() => window.__boards.workspaceId());
  const boardId = await page.evaluate(() => window.__boards.selectedId());
  const me = async p => (await api(p, 'account.get-user'))['user-id'];
  const aliceId = await me(page);
  const boardUrl = await page.evaluate(() => location.href);
  const others = [];
  for (const name of ['Bob', 'Carol', 'Dave']) {
    const {['invite-url']: url} = await api(page, 'workspace.invite', {'workspace-id': workspaceId, email: `${name.toLowerCase()}-${Date.now()}@test.dev`, role: 'member'});
    const user = await login(browser, name, new URL(url).pathname);
    await user.page.goto(boardUrl);
    others.push(user);
  }

  await step('the people on the board are a stack of 24px avatars, 22px apart', async () => {
    const avatars = page.locator('[data-wc=viewers] > span[title]');
    await waitFor(async () => (await avatars.count()) === 3, {message: 'three viewers'});
    const boxes = await avatars.evaluateAll(els => els.map(e => {
      const r = e.getBoundingClientRect();
      const circle = e.querySelector('.avatar-color-circle').getBoundingClientRect();
      return {x: r.x, w: r.width, circle: circle.width, mask: getComputedStyle(e.querySelector('.avatar-color-circle')).maskImage};
    }));
    for (const b of boxes) {
      assert.equal(b.w, 24, 'an avatar is 24px');
      assert.equal(b.circle, 24, 'its circle is 24px too');
    }
    for (let i = 1; i < boxes.length; i++) assert.equal(Math.round(boxes[i].x - boxes[i - 1].x), 22, 'avatars overlap by 2px');
    assert.match(boxes[0].mask, /radial-gradient/, 'the next avatar is cut out of the one before');
    assert.equal(boxes.at(-1).mask, 'none', 'the last one is whole');
  });

  await step('the tour card stays left of the agent panel', async () => {
    // The tour again (as the desktop app's Help menu starts it).
    const tour = page.locator('[data-wc=tour]');
    await page.evaluate(() => $CLJS.local.tour.start_BANG_());
    await tour.waitFor();
    await page.mouse.move(700, 300);
    await page.keyboard.press('ControlOrMeta+k');
    await page.getByPlaceholder('Search commands…').waitFor();
    await page.keyboard.type('agent');
    await page.waitForTimeout(300);
    await page.keyboard.press('Enter');
    await page.locator('[data-wc=ai-sidebar]').waitFor();
    await waitFor(async () => {
      const t = await box(page, '[data-wc=tour]'), a = await box(page, '[data-wc=ai-sidebar]');
      return t.right <= a.x + 1;
    }, {message: 'the tour card beside the agent panel'});
    await page.keyboard.press('Escape');  // closes the tour
    await tour.waitFor({state: 'detached'});
    await page.evaluate(() => $CLJS.uni.flow.dispatch($CLJS.cljs.core.keyword('ai.chat.state', 'set-open'), false));
    await page.locator('[data-wc=ai-sidebar]').waitFor({state: 'detached'});
  });

  await step('Share opens the share menu under the titlebar: its tabs switch in place; Escape and a click outside close it', async () => {
    const menu = page.locator('[data-wc=share-dialog]');
    const placed = async () => {
      const b = await box(page, '[data-wc=share-dialog]');
      assert.equal(Math.round(b.y), 43, 'under the titlebar');
      assert.equal(Math.round(b.right), 1024 - 12, '12px from the right');
      assert.equal(Math.round(b.w), 504);
      assert.ok(b.bottom <= 640, 'inside the window');
      return b;
    };
    await page.locator('[data-wc=share-button]').click();
    await menu.waitFor();
    await placed();
    assert.deepEqual(await menu.getByRole('tab').allTextContents(), ['Share', 'Export', 'Embed', 'Print']);
    await menu.getByRole('tab', {name: 'Export'}).click();
    await menu.getByRole('tab', {name: 'Export', selected: true}).waitFor();
    await placed();
    await page.keyboard.press('Escape');
    await menu.waitFor({state: 'detached'});
    await page.locator('[data-wc=share-button]').click();
    await menu.waitFor();
    await page.mouse.click(700, 500);
    await menu.waitFor({state: 'detached'});
  });

  await step('with no notification open, the inbox is its header, its panel and the empty state', async () => {
    await page.getByRole('link', {name: /Inbox/}).click();
    await page.locator('[data-wc=inbox-empty]').waitFor();
    const panel = await box(page, '[data-wc=inbox]');
    assert.equal(Math.round(panel.y), 48, 'under the titlebar row');
    assert.equal(Math.round(panel.bottom), 640, 'down to the bottom of the window');
    assert.equal(Math.round(panel.w), 360);
    const empty = await box(page, '[data-wc=inbox-empty]');
    assert.ok(Math.abs(empty.x - panel.right) <= 1, 'the empty state beside the panel');
    assert.equal(Math.round(empty.right), 1024);
    assert.ok(await page.locator('[data-wc=inbox-empty] img').isVisible(), 'with its picture');
  });

  await step('an open notification shows its board beside the inbox, fitting the window', async () => {
    await write(others[0].page, workspaceId, [{'item-id': crypto.randomUUID(), 'parent-id': boardId, 'item-type': 'comment',
      data: {content: [[':p', 'Hi ', [':ref', {'user-id': uuid(aliceId)}, '@Alice']]], 'user-id': uuid(await me(others[0].page)),
             'attached-to-id': uuid(crypto.randomUUID())}}]);
    const row = page.locator('[data-wc="notification-list-item"]').first();
    await row.waitFor();
    await row.click();
    await waitFor(async () => (await page.locator('[data-wc=inbox-empty]').count()) === 0, {message: 'the board open'});
    const panel = await box(page, '[data-wc=inbox]');
    const banner = page.locator('[role=banner]').filter({has: page.locator('[data-wc=share-menu-button]')});
    const titlebar = await banner.first().evaluate(e => { const r = e.getBoundingClientRect(); return {x: r.x, right: r.right}; });
    assert.ok(Math.abs(titlebar.x - panel.right) <= 1, `the board's titlebar starts at the inbox's edge (${titlebar.x} vs ${panel.right})`);
    assert.ok(titlebar.right <= 1024 + 1, `and ends inside the window (${titlebar.right})`);
    const select = await box(page, '[aria-description="Select"]');
    assert.ok(select.x > panel.right, 'the toolbar is clear of the inbox');
    assert.ok(await page.locator('[aria-description="Select"]').evaluate(e => {
      const r = e.getBoundingClientRect();
      return e.contains(document.elementFromPoint(r.x + r.width / 2, r.y + r.height / 2));
    }), 'nothing covers the toolbar');
  });

  await step('opening a board from the sidebar leaves the inbox', async () => {
    await page.getByRole('link', {name: /Inbox/}).click();
    await page.locator('[data-wc=inbox]').waitFor();
    await page.locator('[id^=navbar]').getByText('Untitled board', {exact: true}).first().click();
    // The board shows in the pane layout, not hidden behind the inbox's empty state.
    await waitFor(async () => (await page.locator('[data-wc=inbox]').count()) === 0, {message: 'the inbox closed'});
    await page.locator('[aria-description="Select"]').waitFor();
    assert.equal(await page.evaluate(() => window.__boards.selectedId()), boardId);
  });
});
