import {tool, rest} from '../lib/ui.mjs';
// Shift + the mod key and 8 or 7 turns the paragraphs of a note into list
// items, and again back into paragraphs.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await tool(page, 'Sticky note');
    await page.mouse.click(1000, 650);
    await settle();
    await page.keyboard.type('One');
    await page.keyboard.press('Enter');
    await page.keyboard.type('Two');
    await settle();
    await page.keyboard.press('ControlOrMeta+a');
    await page.keyboard.press('ControlOrMeta+a');
    await page.keyboard.press('ControlOrMeta+Shift+8');
    await settle();
    await rest(page);
    await checkpoint('bullets');
    await page.keyboard.press('ControlOrMeta+Shift+7');
    await settle();
    await rest(page);
    await checkpoint('numbers');
    await page.keyboard.press('ControlOrMeta+Shift+7');
    await settle();
    await rest(page);
    await checkpoint('paragraphs');
  }
};
