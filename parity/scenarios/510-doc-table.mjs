import {rest} from '../lib/ui.mjs';
// A doc's slash menu Table inserts a 2x2 table block between the doc's lines.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.locator('[aria-label="Open sidebar"]').first().click().catch(() => {});
    await page.waitForTimeout(800);
    await page.locator('[aria-label="Create new..."]').first().click({force: true});
    await page.waitForTimeout(800);
    await page.getByText('Doc', {exact: true}).first().click();
    await page.waitForTimeout(2000);
    await page.keyboard.type('Table doc');
    await page.keyboard.press('Enter');
    await page.keyboard.type('/Table');
    await settle();
    await page.keyboard.press('Enter');
    await settle();
    await rest(page);
    await checkpoint('inserted');
  }
};
