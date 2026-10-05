import {rest} from '../lib/ui.mjs';
// Mod+escape shows the open board's parent (My boards).
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(700, 500);
    await page.keyboard.press('ControlOrMeta+Escape');
    await settle();
    await rest(page);
    await checkpoint('parent', {doc: false});
  }
};
