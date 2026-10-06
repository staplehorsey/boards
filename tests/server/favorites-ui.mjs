// Favorites in the app: the star in the titlebar, the "Favorites" section of
// the sidebar and the actions menu's entry, kept for the user across browsers.
//
//   BOARDS_URL=http://localhost:8697 node tests/server/favorites-ui.mjs
import {BASE, assert, email, login, run, step, waitFor} from './lib.mjs';

await run('favorites UI', async browser => {
  const alice = await login(browser, 'FavUiAlice');
  const {page} = alice;
  const star = p => p.locator('[data-wc="favorite-star"]');
  const section = p => p.locator('[data-wc="favorites-section"]');

  await step('a board has an empty star and the sidebar has no Favorites yet', async () => {
    await star(page).waitFor();
    assert.equal(await star(page).getAttribute('aria-label'), 'Add to Favorites');
    assert.equal(await star(page).getAttribute('aria-pressed'), 'false');
    assert.equal(await section(page).count(), 0);
  });

  await step('the star adds the board: filled star, a Favorites section, a snackbar', async () => {
    await star(page).click();
    await page.getByText('Added to Favorites').waitFor();
    assert.equal(await star(page).getAttribute('aria-label'), 'Remove from Favorites');
    await section(page).waitFor();
    assert.match(await section(page).innerText(), /favorites/i);
    assert.match(await section(page).innerText(), /Untitled board/);
  });

  await step('it persists on the server and shows in a second browser', async () => {
    const list = await page.evaluate(() => fetch('/api/favorites.list', {method: 'POST', headers: {'content-type': 'application/json'},
      body: JSON.stringify({params: {'workspace-id': window.__boards.workspaceId()}})}).then(r => r.json()));
    assert.equal(list.items.length, 1);
    const second = await login(browser, 'FavUiAlice');
    await section(second.page).waitFor();
    assert.equal(await star(second.page).getAttribute('aria-label'), 'Remove from Favorites');
    // A change in one is heard by the other.
    await star(page).click();
    await waitFor(async () => (await section(second.page).count()) === 0, {message: 'the section to go in the other browser'});
    assert.equal(await star(second.page).getAttribute('aria-label'), 'Add to Favorites');
    await second.ctx.close();
  });

  await step('the actions menu adds and removes too', async () => {
    await page.getByRole('button', {name: 'More', exact: true}).first().click();
    await page.getByRole('menuitem', {name: 'Add to Favorites'}).click();
    await section(page).waitFor();
    await page.getByRole('button', {name: 'More', exact: true}).first().click();
    await page.getByRole('menuitem', {name: 'Remove from Favorites'}).click();
    await page.getByText('Removed from Favorites').waitFor();
    await waitFor(async () => (await section(page).count()) === 0, {message: 'the section to go'});
  });
});
