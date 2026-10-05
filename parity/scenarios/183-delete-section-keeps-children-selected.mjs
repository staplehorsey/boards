import {drawWith, rest} from '../lib/ui.mjs';
// Deleting a section that holds shapes keeps its shapes (they move up to the
// board) and leaves them selected.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [600, 400], [700, 470]);
    await drawWith(page, settle, 'Diagram shapes', [900, 400], [1000, 470]);
    await drawWith(page, settle, 'Section', [560, 330], [1060, 520]);
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(1100, 800);
    await settle();
    // The section's label, above its top left corner.
    await page.mouse.click(575, 320);
    await settle();
    await rest(page);
    await checkpoint('section-selected', {doc: false});
    await page.keyboard.press('Backspace');
    await settle();
    await rest(page);
    await checkpoint('deleted');
  }
};
