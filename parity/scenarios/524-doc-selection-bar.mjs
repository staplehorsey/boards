import {rest} from '../lib/ui.mjs';
// A doc's selection bar: the comment button after the block type, and the
// overflow menu with copy as Markdown, a link to the block, paste, paste as
// and the spelling settings.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.locator('[aria-label="Open sidebar"]').first().click().catch(() => {});
    await page.waitForTimeout(800);
    await page.locator('[aria-label="Create new..."]').first().click({force: true});
    await page.waitForTimeout(800);
    await page.getByText('Doc', {exact: true}).first().click();
    await page.waitForTimeout(2000);
    await page.keyboard.type('My title');
    await page.keyboard.press('Enter');
    await page.keyboard.type('Some words here to select');
    await page.keyboard.press('Shift+Home');
    await settle();
    await rest(page);
    await checkpoint('bar');
    await page.locator('[aria-label="Editor Context Bar"] [aria-label="overflow"] button').first().click();
    await settle();
    await rest(page);
    await checkpoint('overflow');
  }
};
