// Deleted pages (original: items.removed): a tabbed folder's menu has "Show
// deleted pages" with how many there are; the panel lists them with who
// deleted them, and Restore puts a page back while Permanently delete removes
// it for good. A board's "Show deleted files" command opens its own (empty)
// list.
//
//   BOARDS_URL=http://localhost:8697 node tests/server/deleted-pages-ui.mjs
import {BASE, api, assert, login, run, step, waitFor} from './lib.mjs';

await run('deleted pages', async browser => {
  const {page} = await login(browser, 'DelAlice');
  const tabs = page.locator('[data-wc=multipage-tab]');
  const panel = page.locator('[data-wc="removed-items"]');
  const command = async title => {
    await page.keyboard.press('Control+k');
    await page.waitForTimeout(300);
    await page.locator('input:focus').fill(title);
    await page.waitForTimeout(500);
    await page.keyboard.press('Enter');
  };
  let multipage;

  await step('a deleted page is listed under "Show deleted pages", with its count', async () => {
    await page.locator('[id^=navbar]').getByRole('link', {name: 'Private', exact: true}).first().click();
    await page.getByRole('button', {name: '+ New tabbed folder'}).click();
    const add = page.locator('[data-wc=multipage-add-page]');
    await add.waitFor();
    await add.click();
    await page.locator('[data-wc=multipage-new-tab]').getByText('Board', {exact: true}).click();
    await waitFor(async () => (await tabs.count()) === 2, {message: 'two pages'});
    const doomed = await page.evaluate(() => window.__boards.selectedId());
    multipage = (await api(page, 'items.get', {'item-id': doomed}))['parent-id'];
    await page.mouse.click(700, 500);
    await command('Delete board');
    await waitFor(async () => (await tabs.count()) === 1, {message: 'one page left'});
    await page.getByRole('button', {name: /actions|more/i}).first().click();
    const row = page.locator('[data-wc="show-deleted-menu-item"]');
    await row.waitFor();
    assert.match(await row.innerText(), /Show deleted pages\s*1/);
    await row.click();
    await panel.waitFor();
    assert.match(await panel.innerText(), /Deleted pages/);
    assert.equal(await panel.locator('[data-wc="removed-item"]').count(), 1);
    assert.match(await panel.locator('[data-wc="removed-item"]').innerText(), /Deleted moments ago by DelAlice/);
  });

  await step('Restore puts the page back', async () => {
    await panel.locator('[data-wc="removed-item-restore"]').click();
    await waitFor(async () => (await tabs.count()) === 2, {message: 'the page back'});
    await panel.locator('[data-wc="removed-items-empty"]').waitFor();
    assert.equal(await panel.locator('[data-wc="removed-items-empty"]').innerText(), 'No pages have been deleted from this file.');
  });

  await step('Permanently delete removes it for good, on the server too', async () => {
    await tabs.nth(1).click();
    await page.waitForTimeout(500);
    const id = await page.evaluate(() => window.__boards.selectedId());
    await page.mouse.click(700, 500);
    await command('Delete board');
    await panel.locator('[data-wc="removed-item"]').waitFor();
    await panel.locator('[data-wc="removed-item-delete"]').click();
    await panel.locator('[data-wc="removed-items-empty"]').waitFor();
    await waitFor(async () => {
      const kids = await api(page, 'items.list', {'parent-id': multipage});
      const it = kids.find(i => i['item-id'] === id);
      return !it || it.deleted;
    }, {message: 'deleted on the server'});
    await page.locator('[data-wc="removed-items-close"]').click();
    await panel.waitFor({state: 'detached'});
  });

  await step('a board\'s "Show deleted files" command opens its list', async () => {
    await tabs.first().click();
    await page.waitForTimeout(500);
    await page.mouse.click(700, 500);
    await command('Show deleted files');
    await panel.waitFor();
    assert.match(await panel.innerText(), /Deleted files[\s\S]*No files have been deleted from this board\./);
    await command('Hide deleted files');
    await panel.waitFor({state: 'detached'});
  });
});
