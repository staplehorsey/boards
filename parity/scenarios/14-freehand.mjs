import {drag} from '../lib/ui.mjs';
// Draw with the freehand pen (shortcut h).
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.keyboard.press('h');
    await settle();
    await drag(page, [500, 500], [800, 650], 24);
    await page.keyboard.press('Escape');
    await settle();
    await checkpoint('drawn');
  }
};
