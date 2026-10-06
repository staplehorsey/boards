import {drag, drawWith, rest} from '../lib/ui.mjs';
// A new connector opens its label before anything is typed: an empty box
// reading "Add text" that the line breaks around.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [500, 400], [600, 470]);
    await drawWith(page, settle, 'Diagram shapes', [850, 400], [950, 470]);
    await page.mouse.move(700, 300);
    await page.keyboard.press('c');
    await settle();
    await drag(page, [550, 435], [900, 435]);
    await page.waitForTimeout(600);
    await rest(page);
    await checkpoint('empty', {doc: false});
  }
};
