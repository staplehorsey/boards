import {drawWith, drag, rest} from '../lib/ui.mjs';
// Dragging a shape's top left corner past the opposite corner stops at the shape's
// minimum size, keeping its right side.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [600, 400], [720, 480]);
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(660, 420);
    await settle();
    await drag(page, [600, 400], [900, 440], 12);
    await settle();
    await rest(page);
    await checkpoint('squeezed');
  }
};
