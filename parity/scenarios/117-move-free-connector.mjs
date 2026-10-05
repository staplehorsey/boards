import {drag, drawWith, rest} from '../lib/ui.mjs';
// A selected connector with both ends free moves when its line is dragged.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Connector', [500, 400], [800, 400]);
    await page.mouse.click(650, 400);
    await settle();
    await page.waitForTimeout(300);
    await drag(page, [650, 400], [700, 500], 10);
    await settle();
    await page.mouse.move(300, 850);
    await rest(page);
    await checkpoint('moved');
  }
};
