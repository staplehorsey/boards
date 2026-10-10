// The Share tab's one link (Copy link) and the board's link options, as the
// original has them: "Include board position" adds the view after an @,
// "Open in presentation mode" (on a board with frames to present) adds the :p
// option and turns the position off; each copies the link again; Copy link
// says "Link copied" for a moment; and a link with p opens the board
// presenting.
//
//   BOARDS_URL=http://localhost:8297 node tests/server/share-link-options.mjs
import {assert, login, run, step, tool, waitFor} from './lib.mjs';
import {drag} from '../../parity/lib/ui.mjs';

await run('share-link-options', async browser => {
  const alice = await login(browser, 'Alice');
  const {page, ctx} = alice;
  await ctx.grantPermissions(['clipboard-read', 'clipboard-write']);
  await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});

  await step('a board with a section can be presented', async () => {
    await tool(page, 'Section');
    await drag(page, [500, 300], [800, 500]);
    await page.keyboard.press('Escape');
    await waitFor(async () => (await page.evaluate(() => window.__boards.objects())).some(o => !o.deleted), {message: 'a section'});
  });

  const dialog = page.locator('[data-wc="share-dialog"]');
  const copy = dialog.locator('[data-wc="share-copy-link"]');
  const link = () => copy.getAttribute('data-link');
  const clipboard = () => page.evaluate(() => navigator.clipboard.readText());
  await page.getByRole('button', {name: 'Share', exact: true}).click();
  await copy.waitFor();
  const base = await link();
  assert.ok(!base.includes('@'), 'a plain link: ' + base);
  assert.equal(await dialog.locator('input[readonly]').count(), 0, 'no second link field');

  await step('Copy link copies the one link and says so', async () => {
    await copy.click();
    await copy.getByText('Link copied').waitFor();
    assert.equal(await clipboard(), base);
    await copy.getByText('Copy link').waitFor();
  });

  await step('Include board position writes the view after an @, and copies it', async () => {
    await page.locator('[data-wc="share-include-position"]').click();
    await waitFor(async () => (await link()).startsWith(base + '@'), {message: 'the view after an @'});
    await waitFor(async () => (await clipboard()) === await link(), {message: 'copied'});
    await page.locator('[data-wc="share-include-position"]').click();
    await waitFor(async () => (await link()) === base, {message: 'the plain link again'});
  });

  await step('the two switches exclude each other; presentation adds the p option', async () => {
    await page.locator('[data-wc="share-include-position"]').click();
    await waitFor(() => page.locator('[data-wc="share-presentation"]').isDisabled(), {message: 'one at a time'});
    await page.locator('[data-wc="share-include-position"]').click();
    await page.locator('[data-wc="share-presentation"]').click();
    await waitFor(async () => (await link()) === base + '@9kGbMz9Kzt', {message: 'the presentation link'});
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
