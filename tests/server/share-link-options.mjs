// The board link in the Share dialog: "Include board position" adds the view
// after an @, "Open in presentation mode" adds the :p option and turns the
// position off, and a link with it opens the board presenting.
//
//   BOARDS_URL=http://localhost:8297 node tests/server/share-link-options.mjs
import {assert, login, run, step, waitFor} from './lib.mjs';

await run('share-link-options', async browser => {
  const alice = await login(browser, 'Alice');
  const {page} = alice;
  await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
  await page.getByRole('button', {name: 'Share', exact: true}).click();
  const link = page.locator('[data-wc="share-board-link"]');
  await link.waitFor();
  const base = await link.inputValue();
  assert.ok(!base.includes('@'), 'a plain link: ' + base);

  await step('Include board position writes the view after an @', async () => {
    await page.locator('[data-wc="share-include-position"]').click();
    await waitFor(async () => (await link.inputValue()).startsWith(base + '@'), {message: 'the view after an @'});
    await page.locator('[data-wc="share-include-position"]').click();
    await waitFor(async () => (await link.inputValue()) === base, {message: 'the plain link again'});
  });

  await step('the two switches exclude each other; presentation adds the p option', async () => {
    await page.locator('[data-wc="share-include-position"]').click();
    await waitFor(() => page.locator('[data-wc="share-presentation"]').isDisabled(), {message: 'one at a time'});
    await page.locator('[data-wc="share-include-position"]').click();
    await page.locator('[data-wc="share-presentation"]').click();
    await waitFor(async () => (await link.inputValue()) === base + '@9kGbMz9Kzt', {message: 'the presentation link'});
    await waitFor(() => page.locator('[data-wc="share-include-position"]').isDisabled(), {message: 'the position switch is off'});
  });

  await step('a link to a position opens the board at that view; one with p opens presenting', async () => {
    const presenting = async () => (await page.getByRole('button', {name: /exit|stop|end/i}).count()) > 0
      || (await page.locator('[data-wc*="present"]').count()) > 0;
    await page.keyboard.press('Escape');
    await page.goto(base);
    await page.waitForFunction(() => window.__boards?.connected(), null, {timeout: 20000});
    await page.waitForTimeout(2000);
    assert.ok(!(await presenting()), 'a plain link does not present');
    await page.goto(base + '@9kGbMz9Kzt');
    await page.waitForFunction(() => window.__boards?.connected(), null, {timeout: 20000});
    await waitFor(presenting, {message: 'presenting', timeout: 8000});
  });
});
