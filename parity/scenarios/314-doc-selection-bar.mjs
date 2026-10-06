import {rest, tool} from '../lib/ui.mjs';
// The bar over a doc's selected text: it appears with the selection, the marks
// and the quote work from it, and the block type menu turns the block into a heading.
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
    await page.keyboard.type('Hello selected world');
    await page.keyboard.press('Shift+Home');
    await settle();
    await rest(page);
    await checkpoint('bar');
    await tool(page, 'Bold');
    await tool(page, 'Quote');
    await settle();
    await rest(page);
    await checkpoint('bold-quote');
    await tool(page, 'Block type');
    await settle();
    await rest(page);
    await checkpoint('kinds');
    await page.getByText('Heading 2', {exact: true}).first().click();
    await settle();
    await rest(page);
    await checkpoint('heading');
    await tool(page, 'Deselect');
    await settle();
    await rest(page);
    await checkpoint('deselected');
  }
};
