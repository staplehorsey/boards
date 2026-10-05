import {rest} from '../lib/ui.mjs';
// A text box dragged out to a width keeps it (it is no longer autosized), and
// the text wraps inside it.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(600, 400);
    await page.keyboard.press('t');
    await settle();
    await page.mouse.move(600, 400, {steps: 3});
    await page.waitForTimeout(400);
    await page.mouse.down();
    await page.mouse.move(700, 430, {steps: 6});
    await page.mouse.move(800, 460, {steps: 6});
    await settle();
    await rest(page);
    await checkpoint('dragging', {doc: false});
    await page.mouse.up();
    await settle();
    await page.keyboard.type('A text box dragged out to a width wraps its words inside it');
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('typed');
  }
};
