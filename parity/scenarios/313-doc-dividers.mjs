import {rest} from '../lib/ui.mjs';
// The line and section dividers of a doc, from the slash menu.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.locator('[aria-label="Open sidebar"]').first().click().catch(() => {});
    await page.waitForTimeout(800);
    await page.locator('[aria-label="Create new..."]').first().click({force: true});
    await page.waitForTimeout(800);
    await page.getByText('Doc', {exact: true}).first().click();
    await page.waitForTimeout(2000);
    await page.keyboard.type('Title');
    await page.keyboard.press('Enter');
    await page.keyboard.type('before');
    await page.keyboard.press('Enter');
    await page.keyboard.type('/Line divider');
    await page.waitForTimeout(400);
    await page.keyboard.press('Enter');
    await page.keyboard.type('mid');
    await page.keyboard.press('Enter');
    await page.keyboard.type('/Section divider');
    await page.waitForTimeout(400);
    await page.keyboard.press('Enter');
    await page.keyboard.type('after');
    await settle();
    await rest(page);
    await checkpoint('dividers');
  }
};
