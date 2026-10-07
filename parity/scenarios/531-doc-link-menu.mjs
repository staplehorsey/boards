import {rest} from '../lib/ui.mjs';
// The link menu of a doc (Ctrl+Shift+U): the address typed is offered as a link,
// and Enter puts it in the text as a link.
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
    await page.keyboard.type('See ');
    await settle();
    await page.waitForTimeout(500);
    await page.keyboard.press('ControlOrMeta+Shift+u');
    await settle();
    await page.waitForTimeout(500);
    await page.keyboard.type('https://example.com/page');
    await settle();
    await rest(page);
    await checkpoint('menu');
    await page.keyboard.press('Enter');
    await settle();
    await rest(page);
    await checkpoint('linked');
  }
};
