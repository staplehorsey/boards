import {strict as assert} from 'node:assert';
// The Spelling settings dialog: Your dictionary (Edit, words, Save) and the
// language search.
export default {
  fixture: 'basic',
  async run({page, settle}) {
    await page.locator('[aria-label="Open sidebar"]').first().click().catch(() => {});
    await page.waitForTimeout(800);
    await page.locator('[aria-label="Create new..."]').first().click({force: true});
    await page.waitForTimeout(800);
    await page.getByText('Doc', {exact: true}).first().click();
    await page.waitForTimeout(2000);
    await page.keyboard.type('Sp');
    await page.locator('[aria-label="Open command menu"]').click();
    await page.waitForTimeout(500);
    await page.keyboard.type('spelling settings');
    await page.waitForTimeout(500);
    await page.keyboard.press('Enter');
    await settle();
    const dialog = page.locator('[data-wc=spelling-settings]');
    await dialog.waitFor();
    await dialog.getByRole('button', {name: 'Edit'}).click();
    await dialog.locator('textarea').fill('foo, bar baz');
    assert.ok(await dialog.getByText('Separate words with space or comma.').isVisible(), 'helper text');
    await dialog.getByRole('button', {name: 'Save'}).click();
    await settle();
    const shown = await dialog.locator('[data-wc=user-dictionary]').innerText();
    assert.ok(/bar, baz, foo/.test(shown), `words are listed: ${shown}`);
    const all = await dialog.locator('[role=radio]').count();
    await dialog.getByPlaceholder('Search languages…').fill('engl');
    await settle();
    const some = await dialog.locator('[role=radio]').count();
    assert.ok(some > 0 && some < all, `search narrows the languages: ${some} of ${all}`);
  }
};
