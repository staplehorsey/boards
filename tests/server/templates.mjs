// Templates: a board saved as a template lands in a Templates folder (Private
// section), shows in the template browser (search; Use inserts it into the open
// board) and makes a new board from "From template" in the create modal.
// Templates are kept by the server like any board, and are one person's own.
//
//   BOARDS_URL=http://localhost:8297 node tests/server/templates.mjs
import {BASE, api, assert, login, objects, run, step, waitFor} from './lib.mjs';

const tree = page => page.evaluate(() => window.__boards.tree());

await run('templates', async browser => {
  const alice = await login(browser, 'Alice');
  const {page} = alice;
  const boardId = await page.evaluate(() => window.__boards.selectedId());
  await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
  const {token} = await api(page, 'account.create-api-token', {name: 'templates'});
  const res = await fetch(`${BASE}/mcp`, {method: 'POST',
    headers: {'content-type': 'application/json', authorization: `Bearer ${token}`},
    body: JSON.stringify({jsonrpc: '2.0', id: 1, method: 'tools/call',
      params: {name: 'add_objects', arguments: {board_id: boardId, objects: [
        {type: 'sticky', x: 100, y: 100, text: 'Retro: keep'}, {type: 'sticky', x: 400, y: 100, text: 'Retro: stop'}]}}})});
  assert.ok(!(await res.json()).result?.isError);
  await waitFor(async () => (await objects(page)).length >= 2, {message: 'two objects'});

  await step('the board\'s menu saves it as a template, in a Templates folder', async () => {
    await page.getByRole('button', {name: 'More', exact: true}).click();
    await page.locator('[data-wc="save-template-menu-item"]').click();
    const items = await waitFor(async () => {
      const t = await tree(page);
      return t.some(i => i.type === 'folder' && i.title === 'Templates') && t;
    }, {message: 'the Templates folder'});
    const folder = items.find(i => i.type === 'folder' && i.title === 'Templates');
    assert.equal(items.filter(i => i.parent === folder.id && i.type === 'file').length, 1);
  });

  await step('the browser lists it, searches, and Use inserts its objects into the open board', async () => {
    await page.keyboard.press('Escape');
    await page.locator('#template-browser-tool').click();
    await page.locator('[data-wc="template-browser-modal"]').waitFor();
    const cards = page.locator('[data-wc="item-card"]');
    await cards.first().waitFor();
    assert.equal(await cards.count(), 1);
    const search = page.locator('[data-wc="template-browser-modal"] input').first();
    await search.fill('nothing like it');
    await page.getByText(/for that yet/).waitFor();
    await search.fill('');
    await cards.first().waitFor();
    await cards.first().hover({position: {x: 20, y: 10}});
    await page.getByRole('button', {name: 'Use', exact: true}).click({force: true});
    await waitFor(async () => (await objects(page)).filter(o => !o.deleted).length === 4, {message: 'four objects'});
    assert.equal(await page.locator('[data-wc="template-browser-modal"]').count(), 0, 'the dialog closed');
  });

  await step('From template in the create modal makes a new board from it', async () => {
    const before = (await tree(page)).filter(i => i.type === 'file').length;
    await page.keyboard.press('Escape');
    await page.mouse.click(700, 700);
    await page.keyboard.press('Control+Alt+n');
    await page.locator('[data-wc="new-item-modal"], [role=dialog]').first().waitFor();
    await page.keyboard.press('t');
    const cards = page.locator('[data-wc="item-card"]');
    await cards.first().waitFor();
    await cards.first().hover({position: {x: 20, y: 10}});
    await page.getByRole('button', {name: 'Use', exact: true}).click({force: true});
    await waitFor(async () => (await tree(page)).filter(i => i.type === 'file').length === before + 1, {message: 'a new board'});
    await waitFor(async () => (await objects(page)).filter(o => !o.deleted).length === 2, {message: 'its two objects'});
  });

  await step('another person does not see it: templates are in the owner\'s Private section', async () => {
    const bob = await login(browser, 'Bob');
    const t = await tree(bob.page);
    assert.ok(!t.some(i => i.type === 'folder' && i.title === 'Templates'), 'no Templates folder');
    await bob.page.keyboard.press('Escape');
    await bob.page.locator('#template-browser-tool').click();
    await bob.page.locator('[data-wc="template-browser-modal"]').waitFor();
    assert.equal(await bob.page.locator('[data-wc="item-card"]').count(), 0, 'no template cards');
  });
});
