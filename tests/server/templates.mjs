// Templates: a board saved as a template lands in a Templates folder, shows in
// the template browser, and is used for a new board or inserted into an open
// one. Templates are kept by the server like any board.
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

  await step('the browser lists it; Insert adds its objects to the open board', async () => {
    await page.keyboard.press('Escape');
    await page.locator('#template-browser-tool').click();
    await page.locator('[data-wc="template-dialog"]').waitFor();
    assert.equal(await page.locator('[data-wc="template-row"]').count(), 1);
    await page.getByLabel('Search templates').fill('nothing like it');
    await page.locator('[data-wc="no-templates"]').waitFor();
    await page.getByLabel('Search templates').fill('');
    await page.locator('[data-wc="template-insert"]').click();
    await waitFor(async () => (await objects(page)).filter(o => !o.deleted).length === 4, {message: 'four objects'});
    assert.equal(await page.locator('[data-wc="template-dialog"]').count(), 0);
  });

  await step('Use makes a new board from it', async () => {
    const before = (await tree(page)).filter(i => i.type === 'file').length;
    await page.locator('#template-browser-tool').click();
    await page.locator('[data-wc="template-use"]').click();
    await waitFor(async () => (await tree(page)).filter(i => i.type === 'file').length === before + 1, {message: 'a new board'});
    await waitFor(async () => (await objects(page)).filter(o => !o.deleted).length === 2, {message: 'its two objects'});
  });
});
