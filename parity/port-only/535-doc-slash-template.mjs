import {strict as assert} from 'node:assert';
// The slash menu's Template item opens the templates for docs (none yet).
export default {
  fixture: 'basic',
  async run({page, settle}) {
    await page.locator('[aria-label="Open sidebar"]').first().click().catch(() => {});
    await page.waitForTimeout(800);
    await page.locator('[aria-label="Create new..."]').first().click({force: true});
    await page.waitForTimeout(800);
    await page.getByText('Doc', {exact: true}).first().click();
    await page.waitForTimeout(2000);
    await page.keyboard.type('Tpl');
    await page.keyboard.press('Enter');
    await page.keyboard.type('/templ');
    await settle();
    await page.keyboard.press('Enter');
    await settle();
    assert.ok(await page.locator('[data-wc=doc-template-dialog]').count() > 0, 'the dialog opens');
    assert.ok(await page.getByText('Looks like we don’t have a doc template for that yet.').count() > 0);
  }
};
