import {drawWith, drag, rest} from '../lib/ui.mjs';
// c with the connector tool already active switches it to straight lines; a
// drag from one shape to another then draws a straight connector.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [500, 400], [600, 470]);
    await drawWith(page, settle, 'Diagram shapes', [850, 550], [950, 620]);
    await page.mouse.move(700, 300);
    await page.keyboard.press('c');
    await settle();
    await page.keyboard.press('c');
    await settle();
    await checkpoint('straight-tool', {doc: false});
    await drag(page, [550, 435], [900, 585]);
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('connected');
  }
};
