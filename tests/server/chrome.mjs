// Titlebar and command menu with a server: the workspace commands, the limited-access chip a
// viewer sees in place of Share, and the Export shortcut with the canvas focused.
//
//   BOARDS_URL=http://localhost:8297 node tests/server/chrome.mjs
import {api, assert, email, login, run, step, waitFor, closeSettings} from './lib.mjs';

await run('chrome', async browser => {
  const alice = await login(browser, 'Alice');
  const {page} = alice;
  const boardId = await page.evaluate(() => window.__boards.selectedId());
  await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});

  await step('the command menu has the workspace commands', async () => {
    await page.keyboard.press('Control+k');
    const search = page.locator('input:focus');
    for (const title of ['Workspace settings', 'Manage people', 'Create new workspace', 'Log out']) {
      await search.fill(title);
      await page.waitForTimeout(300);
      assert.ok(await page.getByText(title, {exact: true}).count() > 0, `${title} is listed`);
    }
    await search.fill('Manage people');
    await page.waitForTimeout(300);
    await page.keyboard.press('Enter');
    await page.waitForTimeout(500);
    assert.ok(await page.getByText('People', {exact: true}).count() > 0, 'the settings open on the members tab');
    await closeSettings(page);
  });

  await step('the Export shortcut opens the dialog with the canvas focused', async () => {
    await page.mouse.click(700, 600);
    await page.keyboard.press('Control+Shift+E');
    await page.locator('[data-wc="share-dialog"]').waitFor();
    await page.keyboard.press('Escape');
  });

  await step('a viewer sees the View chip instead of Share', async () => {
    await api(page, 'items.share', {'item-id': boardId, email: email('Bob'), role: 'viewer'});
    const bob = await login(browser, 'Bob', `/?item=${boardId}`);
    await waitFor(async () => (await bob.page.getByText('View', {exact: true}).count()) > 0, {message: 'the View chip'});
    assert.equal(await bob.page.locator('[data-wc="share-button"]').count(), 0, 'no Share button for a viewer');
  });
});
