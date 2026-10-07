import {rest} from '../lib/ui.mjs';
// The emoji menu of a doc: a colon and some letters list the emoji by name;
// Enter puts the first in the text.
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
    await page.keyboard.type('Hello :smi');
    await settle();
    await page.waitForTimeout(1500);
    await rest(page);
    await checkpoint('menu');
    await page.keyboard.press('Enter');
    await settle();
    await rest(page);
    await checkpoint('picked');
  }
};
