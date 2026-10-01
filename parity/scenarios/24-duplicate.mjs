import {drawWith, rest} from '../lib/ui.mjs';
// defmod-d duplicates the selection 24px down and right and selects the copy;
// duplicating the copy again repeats the same step.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [600, 400], [720, 480]);
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(660, 420);
    await settle();
    await page.keyboard.press('ControlOrMeta+d');
    await settle();
    await rest(page);
    await checkpoint('duplicated');
    await page.keyboard.press('ControlOrMeta+d');
    await settle();
    await rest(page);
    await checkpoint('again');
  }
};
