import {rest} from '../lib/ui.mjs';
// The slash menu of a doc and the blocks it makes: a callout and a quote.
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
    await page.keyboard.type('/');
    await settle();
    await rest(page);
    await checkpoint('menu');
    await page.keyboard.type('Callout');
    await page.keyboard.press('Enter');
    await page.keyboard.type('Note this');
    await page.keyboard.press('Enter');
    await page.keyboard.press('Enter');
    await page.keyboard.type('> quoted');
    await settle();
    await rest(page);
    await checkpoint('blocks');
  }
};
