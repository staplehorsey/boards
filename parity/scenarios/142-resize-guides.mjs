import {drawWith, rest} from '../lib/ui.mjs';
// Dragging a shape's bottom right corner near another shape's edges snaps to
// them and shows the guides; with alt held it resizes about its centre.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [300, 300], [420, 380]);
    await drawWith(page, settle, 'Diagram shapes', [600, 450], [760, 530]);
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(360, 320);
    await settle();
    await rest(page);
    // The first shape's bottom right corner is at 420,384 on screen.
    await page.mouse.move(420, 384);
    await page.mouse.down();
    await page.mouse.move(560, 470, {steps: 8});
    await page.mouse.move(597, 455, {steps: 8});
    await settle();
    await rest(page);
    await checkpoint('resizing');
    await page.mouse.up();
    await settle();
    await rest(page);
    await checkpoint('resized');
    await page.keyboard.down('Alt');
    await page.mouse.move(597, 455);
    await page.mouse.down();
    await page.mouse.move(640, 500, {steps: 8});
    await page.mouse.up();
    await page.keyboard.up('Alt');
    await settle();
    await rest(page);
    await checkpoint('symmetric');
  }
};
