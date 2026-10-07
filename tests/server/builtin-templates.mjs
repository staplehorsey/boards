// The built-in starter templates in server mode: the browser lists them (with categories) and Use puts
// one into the open board, unless the server hides them (BUILTIN_TEMPLATES=off, which
// account.get-user says as `builtin-templates?: false`): then the browser has none of them.
// Run it against a server with the set on, and against one with it off:
//
//   BOARDS_URL=http://localhost:8297 node tests/server/builtin-templates.mjs
import {api, assert, login, objects, run, step, waitFor} from './lib.mjs';

await run('builtin-templates', async browser => {
  const {page} = await login(browser, 'Alice');
  await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
  const user = await api(page, 'account.get-user');
  const on = user['builtin-templates?'] !== false;
  console.log(`  the server shows the starter set: ${on}`);
  const cards = page.locator('[data-wc="item-card"]');

  await step(on ? 'Suggested lists the starter set and a category narrows it' : 'the browser has no starter set', async () => {
    await page.locator('#template-browser-tool').click();
    await page.locator('[data-wc="template-browser-modal"]').waitFor();
    if (on) {
      await cards.first().waitFor();
      assert.ok(await cards.count() >= 8, 'suggested');
      await page.getByText('Retrospectives', {exact: true}).first().click();
      await waitFor(async () => (await cards.count()) > 0 && (await cards.count()) < 8, {message: 'the retrospectives'});
    } else {
      await page.waitForTimeout(800);
      assert.equal(await cards.count(), 0, 'nothing listed');
      assert.equal(await page.getByText('Retrospectives', {exact: true}).count(), 0, 'no categories');
    }
  });

  if (!on) return;

  await step('Use puts a starter template into the open board', async () => {
    const before = (await objects(page)).filter(o => !o.deleted).length;
    await cards.first().hover({position: {x: 20, y: 10}});
    await page.getByRole('button', {name: 'Use', exact: true}).first().click({force: true});
    await waitFor(async () => (await objects(page)).filter(o => !o.deleted).length > before + 3, {message: 'its objects'});
  });
});
