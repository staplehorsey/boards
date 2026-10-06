import {drawWith, rest} from '../lib/ui.mjs';
// Dragging a free connector's end shows the alignment guides to the shapes'
// edges it lines up with.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [700, 600], [800, 670]);
    await drawWith(page, settle, 'Connector', [500, 400], [600, 400]);
    await page.mouse.click(550, 400);
    await settle();
    await page.waitForTimeout(400);
    await page.mouse.move(600, 400);
    await page.mouse.down();
    await page.mouse.move(650, 380, {steps: 5});
    await page.mouse.move(702, 360, {steps: 5});
    await settle();
    await rest(page);
    await checkpoint('guides');
    await page.mouse.up();
    await settle();
  }
};
