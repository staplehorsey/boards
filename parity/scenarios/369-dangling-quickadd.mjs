import {drawWith, rest} from '../lib/ui.mjs';
// A connector drawn from a shape into empty space shows a quick-add button at
// its loose end; a press adds a copy of the shape there and attaches the end.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [500, 400], [600, 470]);
    await drawWith(page, settle, 'Connector', [550, 435], [900, 435]);
    await page.waitForTimeout(400);
    await page.mouse.move(1000, 800);
    await rest(page);
    await checkpoint('loose-end', {doc: false});
    await page.mouse.move(925, 435);
    await rest(page);
    await checkpoint('hover', {doc: false});
    await page.mouse.click(925, 435);
    await settle();
    await page.keyboard.press('Escape');
    await page.mouse.move(1000, 800);
    await rest(page);
    await checkpoint('added');
  }
};
