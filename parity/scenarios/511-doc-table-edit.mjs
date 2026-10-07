import {rest} from '../lib/ui.mjs';
// A doc's table is edited like a board table: the cell that has the focus takes
// the typing, Tab goes on to the next cell, Escape leaves the cell for the
// table, and a click on a cell selects it.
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
    // Each cell is let take its text before the next key (the original's editors mount as the focus moves).
    for (const [i, text] of ['Head', 'Other', 'Body'].entries()) {
      if (i) { await page.keyboard.press('Tab'); await settle(); }
      await page.keyboard.type(text);
      await settle();
    }
    await page.mouse.move(1000, 800);
    await rest(page);
    await checkpoint('typed');
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(1000, 800);
    await rest(page);
    await checkpoint('cell-focused');
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(1000, 800);
    await rest(page);
    await checkpoint('table-selected');
    await page.mouse.click(1000, 420);
    await settle();
    await page.mouse.move(1000, 800);
    await rest(page);
    await checkpoint('deselected');
    await page.mouse.click(1040, 245);
    await settle();
    await page.mouse.move(1000, 800);
    await rest(page);
    await checkpoint('cell-clicked');
  }
};
