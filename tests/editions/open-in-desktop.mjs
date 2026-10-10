#!/usr/bin/env node
// "Open in desktop app?" (desktop.links): a server's page in a browser offers
// to open a board link in the desktop app once the account has used it, and
// remembers the choice. Against a dev server (DEV_AUTH=1) at BOARDS_URL.
//
//   BOARDS_URL=http://localhost:8099 node tests/editions/open-in-desktop.mjs
import {BASE, assert, login, run, step, waitFor} from '../server/lib.mjs';

// Ticks Remember choice: the original's checkbox (role=checkbox), checked once the page draws it.
async function remember(page) {
  const box = page.locator('[data-wc=remember-open-in-app]');
  await box.click();
  await page.locator('[data-wc=remember-open-in-app][aria-checked=true]').waitFor();
}

const userData = page => page.evaluate(() =>
  fetch('/api/account.get-user', {method: 'POST', headers: {'content-type': 'application/json'}, body: '{"params":{}}'})
    .then(r => r.json()).then(u => u.data));

await run('open in desktop app', async browser => {
  const {page: first, ctx} = await login(browser, 'Linker');
  const boardUrl = await first.evaluate(() => new URL(document.querySelector('[id^=navbar] [data-wc=item]').getAttribute('href'), location.origin).href);
  await first.close();

  await step('nothing is offered before the account used the desktop app', async () => {
    const page = await ctx.newPage();
    await page.goto(boardUrl);
    await page.waitForFunction(() => window.__boards?.connected(), null, {timeout: 20000});
    await page.waitForTimeout(800);
    assert.equal(await page.locator('[data-wc=open-in-desktop]').count(), 0);
    await page.close();
  });

  await step('the desktop app (its user agent) marks the account', async () => {
    const desktop = await browser.newContext({userAgent: 'Mozilla/5.0 (X11; Linux x86_64) Chrome/140 Electron/44 BoardsDesktop/0.1.0'});
    await desktop.addCookies(await ctx.cookies());
    const page = await desktop.newPage();
    await page.goto(boardUrl);
    await page.waitForFunction(() => window.__boards?.connected(), null, {timeout: 20000});
    await waitFor(async () => String(await userData(page)).includes('installed-desktop-app'), {message: 'the flag in the user data'});
    assert.equal(await page.locator('[data-wc=open-in-desktop]').count(), 0, 'no popup in the app itself');
    await desktop.close();
  });

  await step('a board link from elsewhere asks; Open in app with Remember choice keeps "always"', async () => {
    const page = await ctx.newPage();
    await page.goto(boardUrl);
    await page.locator('[data-wc=open-in-app]').waitFor({timeout: 20000});
    assert.match(await page.locator('[data-wc=open-in-desktop]').innerText(), /Open in desktop app\?/);
    await remember(page);
    await page.locator('[data-wc=open-in-app]').click();
    // The browser hands boards://open?url=… to the app (here, to nobody); the page says where it went.
    await page.locator('[data-wc=open-in-desktop]', {hasText: 'Opened in the desktop app'}).waitFor({timeout: 5000});
    assert.equal(await page.evaluate(() => localStorage.getItem('boardsOpenLinksInDesktop')), 'true');
    await page.close();
  });

  await step('with "always", the next link goes to the app without asking', async () => {
    const page = await ctx.newPage();
    await page.goto(boardUrl);
    await page.locator('[data-wc=open-in-desktop]', {hasText: 'Opened in the desktop app'}).waitFor({timeout: 20000});
    assert.equal(await page.locator('[data-wc=open-in-app]').count(), 0, 'no question');
    await page.close();
  });

  await step('Dismiss with Remember choice keeps "never": no more questions', async () => {
    const page = await ctx.newPage();
    await page.goto(boardUrl);
    await page.evaluate(() => localStorage.removeItem('boardsOpenLinksInDesktop'));
    await page.reload();
    await page.locator('[data-wc=open-in-app]').waitFor({timeout: 20000});
    await remember(page);
    await page.locator('[data-wc=dismiss-open-in-app]').click();
    assert.equal(await page.evaluate(() => localStorage.getItem('boardsOpenLinksInDesktop')), 'false');
    await page.reload();
    await page.waitForFunction(() => window.__boards?.connected(), null, {timeout: 20000});
    await page.waitForTimeout(800);
    assert.equal(await page.locator('[data-wc=open-in-desktop]').count(), 0);
    await page.close();
  });
});
