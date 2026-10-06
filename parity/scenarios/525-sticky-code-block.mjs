import {tool} from '../lib/ui.mjs';
// A sticky's text as a code block: the block type menu lists the block types
// of the object, and the bar gains the Syntax Highlighting menu.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await tool(page, 'Sticky note');
    await page.mouse.click(700, 500);
    await settle();
    await page.keyboard.type('x');
    await page.waitForTimeout(500);
    await page.keyboard.type('let x = 1');
    await settle();
    await page.locator('[aria-description="More block types"]').first().click();
    await settle();
    await checkpoint('block-menu', {doc: false});
    await page.locator('text="Code" >> visible=true').first().click();
    await settle();
    await checkpoint('code', {doc: false});
    await page.locator('[aria-description="Syntax Highlighting"]').first().click();
    await settle();
    await checkpoint('languages', {doc: false});
  }
};
