import {rest, tool} from '../lib/ui.mjs';
// Code keeps its quotes straight: the curly quotes typed turn straight as the
// text becomes code, and curly again as it stops being code.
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
    await page.keyboard.type('He said "hi" and \'bye\'');
    await settle();
    await rest(page);
    await checkpoint('typed');
    await page.keyboard.press('Shift+Home');
    await tool(page, 'Code');
    await settle();
    await rest(page);
    await checkpoint('code');
    await page.mouse.move(900, 600);
    await page.waitForTimeout(300);
    await tool(page, 'Code');
    await settle();
    await rest(page);
    await checkpoint('plain');
  }
};
