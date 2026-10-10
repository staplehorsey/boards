// Leaving the page with changes not yet saved: found by parity/fuzz.mjs (server mode), where a
// reload right after typing in a doc lost the last characters. As in the original, the page asks
// before it goes (beforeunload) and sends what is waiting at once.
//
//   BOARDS_URL=http://localhost:8906 node tests/server/unload-warning.mjs
import {assert, login, run, step, waitFor} from './lib.mjs';

const paragraph = page => page.locator('[data-wc=page-viewport] [data-block-id]').nth(1);
const text = async page => (await paragraph(page).innerText({timeout: 3000}).catch(() => '')).replace(/[⁠​]/g, '');

await run('unload-warning', async browser => {
  const {ctx, page} = await login(browser, 'Unload');
  // The server's answers arrive late (a slow link), so the typing is still unacknowledged at the reload.
  await ctx.routeWebSocket(/.*/, ws => {
    const server = ws.connectToServer();
    ws.onMessage(m => server.send(m));
    server.onMessage(m => (typeof m === 'string' && m.startsWith('{"type":"written"')) ? setTimeout(() => ws.send(m), 1500) : ws.send(m));
  });
  await page.reload();
  await page.waitForFunction(() => window.__boards?.connected());

  await step('a new doc, typed into', async () => {
    await page.locator('[aria-label="Open sidebar"]').first().click().catch(() => {});
    await page.locator('[aria-label="Create new..."], [aria-label="Create new…"]').first().click({force: true});
    await page.getByText('Doc', {exact: true}).first().click();
    await page.waitForFunction(() => document.activeElement?.closest?.('[data-wc=page-viewport]'));
    await page.keyboard.type('Unload title');
    await page.keyboard.press('Enter');
    await page.keyboard.type('typed just before leaving');
  });

  let warned = null;
  await step('a reload while saving asks first', async () => {
    assert.ok(await page.evaluate(() => window.__boards.saving()), 'the typing is still being saved');
    page.once('dialog', d => { warned = d.type(); d.accept(); });
    await page.reload();
    assert.equal(warned, 'beforeunload', 'the browser was asked to warn before leaving');
  });

  await step('what was typed is kept', async () => {
    await page.waitForFunction(() => window.__boards?.connected());
    await waitFor(async () => (await text(page)) === 'typed just before leaving', {timeout: 20000, message: 'the paragraph after the reload'});
  });

  await step('with everything saved, a reload does not ask', async () => {
    await waitFor(() => page.evaluate(() => !window.__boards.saving()), {message: 'saved'});
    let asked = false;
    page.once('dialog', d => { asked = true; d.accept(); });
    await page.reload();
    await page.waitForFunction(() => window.__boards?.connected());
    assert.equal(asked, false, 'no warning once saved');
  });
});
