import {rest} from '../lib/ui.mjs';
// A doc's slash menu: the items in groups, narrowed by what is typed.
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
    await page.keyboard.type('Para one');
    await page.keyboard.press('Enter');
    await page.keyboard.type('/');
    await settle();
    await rest(page);
    await checkpoint('menu');
    await page.keyboard.type('head');
    await settle();
    await rest(page);
    await checkpoint('narrowed');
  }
};
