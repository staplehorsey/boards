import {rest} from '../lib/ui.mjs';
// The freehand toolbar's keys: e picks the eraser, s the selector, esc goes
// back to the pen, and q leaves the freehand tool.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.keyboard.press('h');
    await settle();
    await page.mouse.move(700, 700);
    await page.keyboard.press('e');
    await settle();
    await rest(page);
    await checkpoint('eraser', {doc: false});
    await page.keyboard.press('s');
    await settle();
    await rest(page);
    await checkpoint('selector', {doc: false});
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('pen', {doc: false});
    await page.keyboard.press('q');
    await settle();
    await rest(page);
    await checkpoint('left', {doc: false});
  }
};
