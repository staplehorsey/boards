import {drawWith, drag, rest} from '../lib/ui.mjs';
// Alt-dragging a shape drags a copy, leaving the shape where it was.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [600, 400], [720, 480]);
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.down('Alt');
    await drag(page, [660, 440], [860, 540]);
    await page.keyboard.up('Alt');
    await settle();
    await rest(page);
    await checkpoint('copied');
  }
};
