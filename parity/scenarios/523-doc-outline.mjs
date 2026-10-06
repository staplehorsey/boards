import {rest} from '../lib/ui.mjs';
// A doc's outline: marks at the left edge for the title and headings, which
// open into the list of their names while the pointer is over them.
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
    await page.keyboard.type('# Heading one');
    await page.keyboard.press('Enter');
    await page.keyboard.type('Some text under it');
    await page.keyboard.press('Enter');
    await page.keyboard.type('## Second');
    await page.keyboard.press('Enter');
    await page.keyboard.type('More text');
    await settle();
    await rest(page);
    await checkpoint('marks');
    await page.mouse.move(14, 200);
    await settle();
    await rest(page);
    await checkpoint('list');
  }
};
