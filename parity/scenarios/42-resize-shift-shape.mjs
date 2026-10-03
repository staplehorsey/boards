import {drawWith, drag, rest} from '../lib/ui.mjs';
// Shift-dragging a shape's corner keeps its aspect ratio.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [600, 400], [720, 480]);
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(660, 420);
    await settle();
    await page.keyboard.down('Shift');
    await drag(page, [720, 480], [850, 520]);
    await page.keyboard.up('Shift');
    await settle();
    await rest(page);
    await checkpoint('scaled');
  }
};
