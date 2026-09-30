import {drawWith, rest} from '../lib/ui.mjs';
// Deleting a connected shape also deletes its connector; undo and redo with
// the keyboard restore and remove both.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [600, 400], [700, 470]);
    await drawWith(page, settle, 'Diagram shapes', [900, 400], [1000, 470]);
    await drawWith(page, settle, 'Connector', [650, 435], [950, 435]);
    await page.mouse.click(650, 420);
    await page.keyboard.press('Backspace');
    await settle();
    await rest(page);
    await checkpoint('deleted');
    await page.keyboard.press('ControlOrMeta+z');
    await settle();
    await rest(page);
    await checkpoint('undone');
    await page.keyboard.press('ControlOrMeta+Shift+z');
    await settle();
    await rest(page);
    await checkpoint('redone');
  }
};
