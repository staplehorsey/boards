import {tool, rest} from '../lib/ui.mjs';
// The editor moves its own selection: left and right by character and word,
// extended with shift, collapsing to the side it moves to, across blocks;
// select-all grows it from the block to the whole text.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await tool(page, 'Sticky note');
    await page.mouse.click(1000, 650);
    await settle();
    await page.keyboard.type('Hello big world');
    await page.keyboard.press('Enter');
    await page.keyboard.type('Second line');
    await settle();
    await page.keyboard.press('ArrowLeft');
    await page.keyboard.press('Control+ArrowLeft');
    await page.keyboard.press('Shift+ArrowLeft');
    await page.keyboard.press('Shift+Control+ArrowLeft');
    await settle();
    await rest(page);
    await checkpoint('extended');
    await page.keyboard.press('ArrowRight');
    for (let i = 0; i < 20; i++) await page.keyboard.press('ArrowLeft');
    await settle();
    await rest(page);
    await checkpoint('across-blocks');
    await page.keyboard.press('ControlOrMeta+a');
    await settle();
    await rest(page);
    await checkpoint('block');
    await page.keyboard.press('ControlOrMeta+a');
    await settle();
    await rest(page);
    await checkpoint('all');
  }
};
