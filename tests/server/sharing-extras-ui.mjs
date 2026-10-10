// The rest of sharing in the app: the Share button says who can open the
// board (and shows a dot for requests waiting), a guest leaves a board shared
// with them from its menu, and an admin turns public link access off in
// Settings → General, after which the Share dialog offers no public access.
//
//   BOARDS_URL=http://localhost:8850 node tests/server/sharing-extras-ui.mjs
import {BASE, api, assert, email, login, run, step, waitFor, choose, closeSettings} from './lib.mjs';

await run('sharing extras UI', async browser => {
  const ann = await login(browser, 'XtraAnn');
  const {page} = ann;
  const board = await page.evaluate(() => window.__boards.selectedId());
  const tooltip = async () => {
    await page.mouse.move(0, 0);
    await page.locator('[data-wc="share-button"]').hover();
    const tip = page.getByRole('tooltip');
    await tip.waitFor();
    return tip.textContent();
  };

  await step('the Share button says who can open the board', async () => {
    assert.match(await tooltip(), /Current permissions: anyone in workspace can access/);
    await api(page, 'items.set-public-access', {'item-id': board, access: 'comment'});
    await page.reload();
    await page.waitForFunction(() => window.__boards?.connected(), null, {timeout: 20000});
    await waitFor(async () => /anyone with a link can comment/.test(await tooltip()), {message: 'the link in the tooltip'});
  });

  let bo;
  await step('a request for access shows a dot and the count', async () => {
    // Public access would let Bo in without asking.
    await api(page, 'items.set-public-access', {'item-id': board, access: 'disabled'});
    bo = await login(browser, 'XtraBo');
    await api(bo.page, 'items.request-access', {'item-id': board, message: 'Please'});
    await page.reload();
    await page.waitForFunction(() => window.__boards?.connected(), null, {timeout: 20000});
    await page.locator('[data-wc="share-requests-dot"]').waitFor();
    assert.match(await tooltip(), /1 pending request/);
  });

  await step('a guest leaves the board from its menu and is back in their own workspace', async () => {
    await api(page, 'items.share', {'item-id': board, email: email('XtraBo'), role: 'viewer'});
    const own = await bo.page.evaluate(() => window.__boards.workspaceId());
    await bo.page.goto(`${BASE}/?item=${board}`);
    await bo.page.waitForFunction(() => window.__boards?.connected(), null, {timeout: 20000});
    assert.notEqual(await bo.page.evaluate(() => window.__boards.workspaceId()), own, 'a guest of Ann\'s workspace');
    await bo.page.locator('[data-wc="titlebar-overflow"]').first().click();
    bo.page.once('dialog', d => { assert.match(d.message(), /^Leave this board\?/); d.accept(); });
    await bo.page.locator('[data-wc="leave-item-menu-item"]').click();
    await waitFor(async () => (await bo.page.evaluate(() => window.__boards?.connected() && window.__boards.workspaceId()).catch(() => null)) === own,
      {timeout: 20000, message: 'back in their own workspace'});
    const res = await bo.page.evaluate(async id => (await fetch('/api/items.sync-shared', {method: 'POST',
      headers: {'content-type': 'application/json'}, body: JSON.stringify({params: {'item-id': id}})})).status, board);
    assert.equal(res, 403);
  });

  await step('an admin turns public link access off; the Share dialog then offers no public access', async () => {
    await page.getByRole('button', {name: 'Workspace menu'}).click();
    await page.getByRole('menuitem', {name: 'Settings'}).click();
    const dialog = page.getByRole('dialog', {name: 'Workspace settings'});
    await dialog.getByRole('tab', {name: 'Workspace'}).click();
    await choose(dialog.getByLabel('Public link access'), 'disabled');
    await waitFor(async () => (await api(page, 'workspace.get-link-access', {'workspace-id': await page.evaluate(() => window.__boards.workspaceId())}))['workspace-external-links'] === 'disabled',
      {message: 'saved'});
    await closeSettings(page);
    await page.locator('[data-wc="share-button"]').click();
    await page.locator('[data-wc="share-links-disabled"]').waitFor();
    assert.equal(await page.locator('[data-wc="share-public-access"]').count(), 0);
  });
});
