import {rest} from '../lib/ui.mjs';
// Wheel and pinch over the toolbar stay in the toolbar: the board neither
// scrolls nor zooms.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await settle();
    await page.mouse.move(42, 400);
    await page.mouse.wheel(0, 300);
    await settle();
    await page.keyboard.down('Control');
    await page.mouse.wheel(0, -200);
    await page.keyboard.up('Control');
    await settle();
    await page.mouse.move(700, 900);
    await rest(page);
    await checkpoint('wheeled');
  }
};
