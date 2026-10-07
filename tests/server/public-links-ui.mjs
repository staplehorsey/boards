// Public access in the app: an editor lets anyone with the link comment, and
// allows anonymous comments, in the Share dialog; someone without an account
// opens the board's own address and
// sees the board read-only, with Log in and Sign up in place of the
// workspace's menu; the Embed tab's code (theme, public access) opens the
// board alone, as on another site.
//
//   BOARDS_URL=http://localhost:8850 node tests/server/public-links-ui.mjs
import {BASE, api, assert, login, run, step, waitFor} from './lib.mjs';

await run('public links UI', async browser => {
  const ann = await login(browser, 'PubUiAnn');
  const {page} = ann;
  const board = await page.evaluate(() => window.__boards.selectedId());
  const dialog = page.locator('[data-wc="share-dialog"]');
  let url;

  await step('the Share dialog lets anyone with the link comment, and allows anonymous comments', async () => {
    await page.locator('[data-wc="share-button"]').click();
    await dialog.waitFor();
    await dialog.getByLabel('Anyone with a link').selectOption('comment');
    url = await waitFor(async () => (await dialog.locator('[data-wc="share-link"]').count()) && dialog.locator('[data-wc="share-link"]').inputValue(),
      {message: 'the link'});
    // The board's own address.
    assert.equal(url, await dialog.locator('[data-wc="share-board-link"]').inputValue());
    await dialog.locator('[data-wc="share-allow-anonymous"]').click();
    await waitFor(async () => (await api(page, 'items.get-public-access', {'item-id': board}))['allow-visitor-updates'],
      {message: 'allowed'});
    await page.keyboard.press('Escape');
  });

  await step('someone without an account opens the link and sees the board, with Log in and Sign up', async () => {
    const ctx = await browser.newContext({viewport: {width: 1200, height: 800}});
    const visitor = await ctx.newPage();
    const failed = [];
    visitor.on('response', r => { if (r.url().includes('/api/') && r.status() >= 400) failed.push(`${r.status()} ${new URL(r.url()).pathname}`); });
    visitor.on('pageerror', e => failed.push(`pageerror ${e.message}`));
    await visitor.goto(url);
    await visitor.waitForFunction(() => window.__boards?.connected(), null, {timeout: 20000});
    assert.equal(await visitor.evaluate(() => window.__boards.selectedId()), board);
    await visitor.getByRole('button', {name: 'Workspace menu'}).click();
    await visitor.getByRole('menuitem', {name: 'Log in'}).waitFor();
    await visitor.getByRole('menuitem', {name: 'Sign up'}).waitFor();
    assert.equal(await visitor.getByRole('menuitem', {name: 'Create new workspace'}).count(), 0);
    await visitor.keyboard.press('Escape');
    // The first account.get-user finds no account (401); the app then asks for a
    // visitor session for the board (account.get-visitor-token), as the original.
    assert.deepEqual(failed, ['401 /api/account.get-user'], 'the app asks the server only what a visitor may');
    await ctx.close();
  });

  let code;
  await step('the Embed tab: public access, the theme, and the code', async () => {
    await page.locator('[data-wc="share-button"]').click();
    await dialog.getByRole('tab', {name: 'Embed'}).click();
    const tab = page.locator('[data-wc="embed-tab"]');
    await tab.waitFor();
    assert.match(await tab.locator('[data-wc="embed-audience"]').textContent(), /Anyone will be able to see the content/);
    await tab.getByLabel('Theme').selectOption('dark');
    code = await waitFor(async () => { const c = await tab.locator('[data-wc="embed-code"]').inputValue(); return c.includes('dark') && c; },
      {message: 'the code follows the theme'});
    assert.match(code, /^<iframe style="border:none" width="800" height="450" src="http:\/\/[^"]+\/embed\/[1-9A-HJ-NP-Za-km-z]{20,24}\?color-mode=dark"><\/iframe>$/);
    await page.keyboard.press('Escape');
  });

  await step('the code\'s address opens the board alone, in embed mode', async () => {
    const src = code.match(/src="([^"]+)"/)[1];
    const ctx = await browser.newContext({viewport: {width: 800, height: 450}});
    const embed = await ctx.newPage();
    await embed.goto(src);
    await embed.waitForFunction(() => window.__boards?.connected(), null, {timeout: 20000});
    assert.equal(await embed.evaluate(() => window.__boards.selectedId()), board);
    assert.match(embed.url(), /embed=1/);
    await embed.waitForTimeout(500);
    assert.equal(await embed.getByRole('button', {name: 'Workspace menu'}).count(), 0, 'no navbar');
    assert.equal(await embed.locator('[data-wc="share-button"]').count(), 0, 'no titlebar');
    await ctx.close();
  });

  await step('turning public access off in the Embed tab turns it off', async () => {
    await page.locator('[data-wc="share-button"]').click();
    await dialog.getByRole('tab', {name: 'Embed'}).click();
    await page.locator('[data-wc="embed-tab"] [aria-label="Enable public access"] [role="switch"]').click();
    await waitFor(async () => (await api(page, 'items.get-public-access', {'item-id': board})).access === 'disabled', {message: 'off'});
    await page.locator('[data-wc="embed-audience"]', {hasText: 'Only workspace members'}).waitFor();
    // The code stays the same address; it opens for members only now.
    const res = await fetch(code.match(/src="([^"]+)"/)[1].replace(/^https?:\/\/[^/]+/, BASE), {redirect: 'manual'});
    assert.equal(res.status, 404);
  });
});
