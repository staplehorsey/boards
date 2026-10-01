import {drawWith, drag, rest} from '../lib/ui.mjs';
// Dragging a selected shape's bottom right corner resizes it (snapping to
// the grid); dragging its bottom edge changes only the height.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [600, 400], [720, 480]);
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(660, 420);
    await settle();
    await drag(page, [720, 480], [790, 540]);
    await settle();
    await rest(page);
    await checkpoint('corner');
    await drag(page, [672, 540], [672, 580]);
    await settle();
    await rest(page);
    await checkpoint('edge');
  }
};
