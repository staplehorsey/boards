import {rest} from '../lib/ui.mjs';
// A new doc from the create menu: an empty page with its title and the hint,
// then a title and two paragraphs typed into it.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.locator('[aria-label="Open sidebar"]').first().click().catch(() => {});
    await page.waitForTimeout(800);
    await page.locator('[aria-label="Create new..."]').first().click({force: true});
    await page.waitForTimeout(800);
    await page.getByText('Doc', {exact: true}).first().click();
    await page.waitForTimeout(2000);
    await rest(page);
    await checkpoint('new');
    await page.keyboard.type('My title');
    await page.keyboard.press('Enter');
    await page.keyboard.type('First paragraph with words');
    await page.keyboard.press('Enter');
    await page.keyboard.type('Second');
    await settle();
    await rest(page);
    await checkpoint('typed');
  }
};
