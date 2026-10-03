import {drag, place, rest} from '../lib/ui.mjs';
// Shift-dragging a sticky's corner keeps its aspect ratio; a sticky's text
// scales with it.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await place(page, settle, 'Sticky note', 500, 400, 'Scaled');
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(600, 500);
    await settle();
    await page.keyboard.down('Shift');
    await drag(page, [744, 636], [864, 700]);
    await page.keyboard.up('Shift');
    await settle();
    await rest(page);
    await checkpoint('scaled');
  }
};
