import {rest} from '../lib/ui.mjs';
// Select every object with defmod-a, then delete them.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.click(1200, 800);
    await page.keyboard.press('ControlOrMeta+a');
    await settle();
    await rest(page);
    await checkpoint('selected', {doc: false});
    await page.keyboard.press('Backspace');
    await settle();
    await rest(page);
    await checkpoint('deleted');
  }
};
