// Duplicating a duplicate that was moved repeats the move: each copy lands as far from the
// last as that one is from its original.
import {drawWith, drag, rest} from '../lib/ui.mjs';
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [500, 400], [600, 470]);
    await page.keyboard.press('ControlOrMeta+d');
    await settle();
    // The copy sits at +24,+24; drag it by (140, 60).
    await drag(page, [560, 430], [700, 490]);
    await settle();
    await page.keyboard.press('ControlOrMeta+d');
    await settle();
    await page.keyboard.press('ControlOrMeta+d');
    await settle();
    await page.mouse.move(300, 850);
    await rest(page);
    await checkpoint('three');
  }
};
