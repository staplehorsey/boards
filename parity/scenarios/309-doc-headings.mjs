import {rest} from '../lib/ui.mjs';
// Typing # , ## and ### at a doc block's start makes headings; the outline
// marks and the block handle follow.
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
    for (const t of ['# Big', '## Mid', '### Small']) {
      await page.keyboard.type(t);
      await page.keyboard.press('Enter');
    }
    await page.keyboard.type('plain text');
    await settle();
    await rest(page);
    await checkpoint('headings');
  }
};
