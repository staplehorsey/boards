import {drawWith, rest} from '../lib/ui.mjs';
// Duplicating near the edge of the view pans so the copies stay in sight.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [1250, 820], [1370, 900]);
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(1310, 840);
    await settle();
    for (let i = 0; i < 3; i++) {
      await page.keyboard.press('ControlOrMeta+d');
      await settle();
    }
    await rest(page);
    await checkpoint('duplicated');
  }
};
