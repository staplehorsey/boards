// Tabbed folders (:multipage items) with two people: new, renamed, reordered and deleted tabs show
// live on the other side and stay after a reload; a tab's link opens it; a page's board edits and their undo reach the
// other side; a page's changes are in its history; a board's Add page wraps it in a tabbed folder;
// a tabbed folder exports and imports with its pages.
//
//   BOARDS_URL=http://localhost:8905 node tests/server/multipage.mjs
import {BASE, api, assert, editing, login, objects, ready, run, step, tool, waitFor} from './lib.mjs';

await run('multipage', async browser => {
  const alice = await login(browser, 'MpAlice');
  const workspaceId = await alice.page.evaluate(() => window.__boards.workspaceId());
  const {['invite-url']: inviteUrl} = await api(alice.page, 'workspace.invite', {'workspace-id': workspaceId, email: 'mpbob@test.dev'});
  const bob = await login(browser, 'MpBob', new URL(inviteUrl).pathname);
  const a = alice.page, b = bob.page;
  const tabs = p => p.locator('[data-wc=multipage-tab]');
  const labels = async p => (await tabs(p).allInnerTexts()).map(s => s.trim());
  const current = p => p.locator('[data-wc=multipage-tab][aria-current=page]').innerText().then(s => s.trim());
  const tree = p => p.evaluate(() => window.__boards.tree());
  const same = async (p, want, message) => waitFor(async () => JSON.stringify(await labels(p)) === JSON.stringify(want), {message});
  const section = async p => {
    await p.locator('[id^=navbar]').getByText("MpAlice's workspace", {exact: true}).last().click();
    await p.getByRole('button', {name: '+ New tabbed folder'}).waitFor();
  };
  const addPage = async (p, kind) => {
    const before = await tabs(p).count();
    await p.locator('[data-wc=multipage-add-page]').click();
    await p.locator('[data-wc=multipage-new-tab]').getByText(kind, {exact: true}).click();
    await waitFor(async () => (await tabs(p).count()) === before + 1, {message: `a ${kind} page`});
  };
  const renameSelected = async (p, title) => {
    const input = p.locator('[data-wc=item-name-input]');
    if (!(await input.count())) await p.locator('[data-wc=multipage-tab][aria-current=page] [data-wc=item-name]').click();
    await input.fill(title);
    await p.keyboard.press('Enter');
    await input.waitFor({state: 'detached'});
  };
  // Opens the tab titled `title` (a click on the open tab's title would rename it).
  const openTab = async (p, title) => {
    if ((await current(p)) !== title) await tabs(p).filter({hasText: title}).first().click();
    await waitFor(async () => (await current(p)) === title, {message: `on ${title}`});
  };
  let multipage;

  await step('a new tabbed folder and its new tabs show on the other side, live', async () => {
    await section(a);
    await a.getByRole('button', {name: '+ New tabbed folder'}).click();
    await a.locator('[data-wc=multipage-add-page]').waitFor();
    multipage = await waitFor(async () => (await tree(a)).find(i => i.type === 'multipage'), {message: 'the tabbed folder'});
    await renameSelected(a, 'One');
    await waitFor(async () => (await tree(b)).some(i => i.id === multipage.id), {message: 'Bob has the tabbed folder'});
    await b.locator('[id^=navbar]').getByText(multipage.title, {exact: true}).first().click();
    await same(b, ['One'], 'Bob sees the first tab');
    await addPage(a, 'Board');
    await renameSelected(a, 'Two');
    await addPage(a, 'Doc');
    await same(b, ['One', 'Two', 'untitled'], 'Bob sees the new tabs');
    assert.equal(await current(b), 'One', 'Bob stays on his tab');
  });

  await step('a renamed tab and a renamed tabbed folder show on the other side, live', async () => {
    // Alice is on the doc she added last.
    assert.equal(await a.locator('[data-wc=multipage-tab][aria-current=page]').getAttribute('data-item-id'),
                 await tabs(a).nth(2).getAttribute('data-item-id'));
    await renameSelected(a, 'Three');
    await same(b, ['One', 'Two', 'Three'], 'Bob sees the doc renamed');
    // The tabbed folder's own title comes first, in the titlebar over the tabs.
    await a.locator('[data-wc=item-name]').first().click();
    const input = a.locator('[data-wc=item-name-input]');
    await input.fill('Tabbed plan');
    await a.keyboard.press('Enter');
    await waitFor(async () => (await tree(b)).find(i => i.id === multipage.id)?.title === 'Tabbed plan', {message: 'Bob has the new name'});
    await b.locator('[id^=navbar]').getByText('Tabbed plan', {exact: true}).first().waitFor();
  });

  await step('reordered tabs show on the other side, live', async () => {
    const t = tabs(a);
    const box = await t.nth(2).boundingBox();
    const first = await t.nth(0).boundingBox();
    await a.mouse.move(box.x + box.width / 2, box.y + box.height / 2);
    await a.mouse.down();
    await a.mouse.move(first.x + 4, box.y + box.height / 2, {steps: 8});
    await a.mouse.up();
    await same(a, ['Three', 'One', 'Two'], 'Alice reordered');
    await same(b, ['Three', 'One', 'Two'], 'Bob sees the new order');
  });

  await step('a deleted tab goes on both sides; Show deleted pages puts it back', async () => {
    await openTab(a, 'Two');
    await tabs(a).nth(2).locator('[data-wc=multipage-tab-more]').click();
    await a.locator('[data-wc=delete-file-menu-item]').click();
    await same(a, ['Three', 'One'], 'Alice deleted Two');
    await same(b, ['Three', 'One'], 'Bob sees Two go');
    await a.getByRole('button', {name: /actions|more/i}).first().click();
    await a.locator('[data-wc="show-deleted-menu-item"]').click();
    await a.locator('[data-wc="removed-item"]').first().hover();
    await a.locator('[data-wc="removed-item-restore"]').first().click();
    await same(a, ['Three', 'One', 'Two'], 'Alice restored Two');
    await same(b, ['Three', 'One', 'Two'], 'Bob sees Two back');
    await a.locator('[data-wc="removed-items-close"]').click().catch(() => {});
  });

  await step('tabs, titles and order stay after a reload', async () => {
    for (const p of [a, b]) {
      await p.reload();
      await ready(p);
      await p.locator('[id^=navbar]').getByText('Tabbed plan', {exact: true}).first().click();
      await same(p, ['Three', 'One', 'Two'], 'the tabs after a reload');
    }
  });

  await step('a tab\'s Copy link opens that tab, for the other person too', async () => {
    await a.context().grantPermissions(['clipboard-read', 'clipboard-write']);
    await openTab(a, 'Two');
    await tabs(a).filter({hasText: 'Two'}).locator('[data-wc=multipage-tab-more]').click();
    await a.getByText('Copy link', {exact: true}).click();
    const link = await a.evaluate(() => navigator.clipboard.readText());
    await openTab(a, 'Three');
    const other = await bob.ctx.newPage();
    await other.goto(link);
    await ready(other);
    await waitFor(async () => (await current(other).catch(() => '')) === 'Two', {message: 'the link opens Two'});
    await same(other, ['Three', 'One', 'Two'], 'with its tabs');
    await other.close();
  });

  await step('a page\'s board edits and their undo reach the other side; the page keeps its history', async () => {
    await openTab(a, 'One');
    await openTab(b, 'One');
    await a.mouse.click(700, 500);
    await tool(a, 'Sticky note');
    await a.mouse.click(700, 500);
    await editing(a);
    await a.keyboard.type('Hello');
    await a.keyboard.press('Escape');
    await waitFor(async () => (await objects(b)).some(o => o.text === 'Hello' && !o.deleted), {message: 'Bob sees the note'});
    await a.keyboard.press('Escape');
    await a.keyboard.press('ControlOrMeta+z');
    await a.keyboard.press('ControlOrMeta+z');
    await waitFor(async () => !(await objects(b)).some(o => !o.deleted && o.type), {message: 'Bob sees the note undone'});
    const one = (await tree(a)).find(i => i.title === 'One');
    const log = await api(a, 'items.list-log', {'item-id': one.id, limit: 500});
    assert.ok(log.length > 0, 'the page has a history');
  });

  await step('Add page on a board makes it a tabbed folder with the new page', async () => {
    await section(a);
    const before = await a.evaluate(() => window.__boards.selectedId());
    await a.locator('[id^=navbar]').getByText('Untitled board', {exact: true}).first().click();
    // The click opens the board a moment later: wait for it, rather than read what was open before.
    await waitFor(async () => (await a.evaluate(() => window.__boards.selectedId())) !== before, {message: 'the board opened'});
    const board = await a.evaluate(() => window.__boards.selectedId());
    await a.getByRole('button', {name: /actions|more/i}).first().click();
    await a.locator('[data-wc=add-page-submenu]').click();
    await a.locator('[data-wc=add-board-page]').click();
    const wrapped = await waitFor(async () => {
      const t = await tree(a);
      const item = t.find(i => i.id === board);
      const parent = item && t.find(i => i.id === item.parent);
      return parent?.type === 'multipage' && parent;
    }, {message: 'the board is in a tabbed folder'});
    assert.equal(wrapped.title, 'Untitled board', 'named after the board');
    await waitFor(async () => (await tabs(a).count()) === 2, {message: 'two tabs'});
    await waitFor(async () => (await tree(b)).filter(i => i.parent === wrapped.id).length === 2, {message: 'Bob has both pages'});
  });

  await step('a tabbed folder exports and imports with its pages', async () => {
    const bytes = await a.evaluate(async id => {
      const res = await fetch('/api/workspace.export', {method: 'POST', credentials: 'same-origin',
        headers: {'content-type': 'application/json'}, body: JSON.stringify({params: {'item-id': id}})});
      if (!res.ok) throw new Error('export ' + res.status);
      return [...new Uint8Array(await res.arrayBuffer())];
    }, multipage.id);
    const result = await a.evaluate(async ([bytes, ws]) => {
      const res = await fetch(`/api/workspace.import?workspace-id=${ws}`, {method: 'POST', credentials: 'same-origin',
        headers: {'content-type': 'application/octet-stream'}, body: new Uint8Array(bytes)});
      return res.json();
    }, [bytes, workspaceId]);
    assert.equal(result.roots?.[0]?.['item-type'], 'multipage', JSON.stringify(result));
    const copy = result.roots[0]['item-id'];
    const pages = await api(a, 'items.list', {'parent-id': copy});
    assert.deepEqual(pages.filter(p => !p.deleted).map(p => p.title).sort(), ['One', 'Three', 'Two']);
  });
});
