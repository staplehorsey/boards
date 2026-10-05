import {drawWith, rest} from '../lib/ui.mjs';
// Dragging a shape level with two others shows the alignment guides, and at
// the same gap as theirs it snaps there and shows the spacing marks.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [300, 300], [400, 380]);
    await drawWith(page, settle, 'Diagram shapes', [500, 300], [600, 380]);
    await drawWith(page, settle, 'Diagram shapes', [700, 560], [800, 640]);
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(750, 600);
    await page.mouse.down();
    await page.mouse.move(760, 450, {steps: 8});
    await page.mouse.move(752, 343, {steps: 8});
    await settle();
    await rest(page);
    await checkpoint('dragging');
    await page.mouse.up();
    await settle();
    await rest(page);
    await checkpoint('dropped');
  }
};
