import {rest} from '../lib/ui.mjs';
// defmod-g groups the selection; defmod-shift-g ungroups it.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.click(1200, 800);
    await page.keyboard.press('ControlOrMeta+a');
    await settle();
    await page.keyboard.press('ControlOrMeta+g');
    await settle();
    await rest(page);
    await checkpoint('grouped');
    await page.keyboard.press('ControlOrMeta+Shift+g');
    await settle();
    await rest(page);
    await checkpoint('ungrouped');
  }
};
