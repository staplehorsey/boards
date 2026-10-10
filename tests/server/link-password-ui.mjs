// Public access with a password, and the request access page, from the app:
// the Share dialog turns on public access with a password; someone else opens
// the board's address and is asked for the password; a person with no access
// to a board asks for it, and the board's editors answer in the Share dialog.
//
//   BOARDS_URL=http://localhost:8697 node tests/server/link-password-ui.mjs
import {BASE, api, assert, login, run, step, waitFor, choose} from './lib.mjs';

await run('link passwords and access requests UI', async browser => {
  const alice = await login(browser, 'LinkAlice');
  const {page} = alice;
  const dialog = p => p.locator('[data-wc="share-dialog"]');
  let boardId, link;

  await step('the Share dialog turns public access on with a password', async () => {
    boardId = await page.evaluate(() => window.__boards.selectedId());
    await page.locator('[data-wc="share-button"]').click();
    await dialog(page).waitFor();
    await choose(dialog(page).locator('[data-wc="share-public-access"]'), 'view');
    // Require password, under Anyone with a link (the original's ATf).
    await dialog(page).locator('[data-wc="share-require-password"]').click();
    // Short passwords are refused before they are sent.
    await dialog(page).locator('[data-wc="share-link-password"]').fill('short');
    assert.ok(await dialog(page).locator('[data-wc="share-save-password"]').isDisabled());
    await dialog(page).locator('[data-wc="share-link-password"]').fill('open-sesame');
    await dialog(page).locator('[data-wc="share-save-password"]').click();
    await dialog(page).locator('[data-wc="share-has-password"]').waitFor();
    assert.equal(await dialog(page).locator('[data-wc="share-require-password"]').getAttribute('aria-checked'), 'true');
    link = await dialog(page).locator('[data-wc="share-copy-link"]').getAttribute('data-link');
    assert.ok(!link.includes('/share/') && !link.includes('open-sesame'), link);
    assert.equal((await api(page, 'items.get-public-access', {'item-id': boardId}))['password?'], true);
    await page.keyboard.press('Escape');
  });

  await step('someone opening the link is asked for the password, and a wrong one is refused', async () => {
    const bob = await login(browser, 'LinkBob', new URL(link).pathname);
    const p = bob.page;
    await p.locator('[data-wc="password-required"]').waitFor();
    assert.match(await p.locator('[data-wc="password-required"]').innerText(), /This link is password protected\./);
    await p.getByLabel('Password', {exact: true}).fill('not-it-at-all');
    await p.getByRole('button', {name: 'Unlock'}).click();
    await p.getByRole('alert').getByText(/isn't right/).waitFor();
    await p.getByLabel('Password', {exact: true}).fill('open-sesame');
    await p.getByRole('button', {name: 'Unlock'}).click();
    // The board opens, as a guest's shared item.
    await waitFor(async () => (await p.evaluate(() => window.__boards?.selectedId?.()).catch(() => null)) === boardId, {message: 'the shared board'});
    assert.equal((await p.evaluate(() => window.__boards.account())).guest, true);
    // Unlocked once: the link opens straight away now.
    await p.goto(`${BASE}${new URL(link).pathname}`);
    await waitFor(async () => (await p.evaluate(() => window.__boards?.selectedId?.()).catch(() => null)) === boardId, {message: 'the board again'});
    await bob.ctx.close();
  });

  await step('a person without access is offered to request it', async () => {
    await api(page, 'items.set-public-access', {'item-id': boardId, access: 'disabled'});
    const eve = await login(browser, 'LinkEve', `/?item=${boardId}`);
    const p = eve.page;
    await p.locator('[data-wc="request-access"]').waitFor();
    assert.match(await p.locator('[data-wc="request-access"]').innerText(), /You don't have access to this content, but you may request it from LinkAlice\./);
    await p.getByLabel('Message').fill('Can I join in?');
    await p.getByRole('button', {name: 'Send request'}).click();
    await p.getByText('Request sent').waitFor();
    await p.getByText("We'll email you if your request is approved or denied.").waitFor();
    // Asking again after a reload shows the same.
    await p.goto(`${BASE}/?item=${boardId}`);
    await p.getByText('Request sent').waitFor();

    await step('the board\'s editors see the request in the Share dialog and let them in', async () => {
      await page.locator('[data-wc="share-button"]').click();
      await dialog(page).locator('[data-wc="access-requests"]').waitFor();
      assert.match(await dialog(page).locator('[data-wc="access-requests"]').innerText(), /Can I join in\?/);
      await dialog(page).getByRole('button', {name: /^Allow .* to view$/}).click();
      await dialog(page).locator('[data-wc="access-requests"]').waitFor({state: 'detached'});
      await p.goto(`${BASE}/?item=${boardId}`);
      await waitFor(async () => (await p.evaluate(() => window.__boards?.selectedId?.()).catch(() => null)) === boardId, {message: 'Eve in the board'});
    });
    await eve.ctx.close();
  });
});
