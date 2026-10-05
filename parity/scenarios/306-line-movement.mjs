import {tool, rest} from '../lib/ui.mjs';
// Up, down, Home and End move the caret by the lines a note's text wraps
// into, keeping the column through shorter lines, and shift extends.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await tool(page, 'Sticky note');
    await page.mouse.click(1000, 650);
    await settle();
    await page.keyboard.type('The quick brown fox jumps over the lazy dog and runs far away');
    await page.keyboard.press('Enter');
    await page.keyboard.type('Short');
    await page.keyboard.press('Enter');
    await page.keyboard.type('Another fairly long line of words here to wrap');
    await settle();
    await page.keyboard.press('Home');
    await page.keyboard.press('ArrowUp');
    await page.keyboard.press('ArrowUp');
    await settle();
    await rest(page);
    await checkpoint('up');
    await page.keyboard.press('End');
    await page.keyboard.press('Shift+ArrowDown');
    await page.keyboard.press('Shift+ArrowDown');
    await settle();
    await rest(page);
    await checkpoint('extended');
  }
};
