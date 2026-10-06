import {rest} from '../lib/ui.mjs';
// A toggle list item in a doc: the blocks after it nest under it, and its
// chevron collapses them.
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
    await page.keyboard.type('/Toggle list');
    await page.waitForTimeout(400);
    await page.keyboard.press('Enter');
    await page.keyboard.type('Head');
    await page.keyboard.press('Enter');
    await page.keyboard.type('child one');
    await page.keyboard.press('Enter');
    await page.keyboard.type('child two');
    await settle();
    await rest(page);
    await checkpoint('open');
    const li = page.locator('li[data-block-id]').first();
    const b = await li.boundingBox();
    await page.mouse.click(b.x + 14, b.y + 13);
    await settle();
    await rest(page);
    await checkpoint('collapsed');
  }
};
