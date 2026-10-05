import {drag, drawWith, rest} from '../lib/ui.mjs';
// Resizing a selection scales a free connector in it with the rest.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [500, 400], [600, 470]);
    await drawWith(page, settle, 'Connector', [700, 300], [900, 350]);
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('ControlOrMeta+a');
    await settle();
    await rest(page);
    await checkpoint('selected', {doc: false});
    await drag(page, [900, 470], [1100, 600], 10);
    await settle();
    await page.mouse.move(300, 850);
    await rest(page);
    await checkpoint('resized');
  }
};
