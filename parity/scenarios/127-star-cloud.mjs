import {rest} from '../lib/ui.mjs';
// v places a star and j a cloud: shapes drawn round an ellipse through
// spikes placed at random (so their outlines differ from run to run).
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    for (const [key, x] of [['v', 400], ['j', 800]]) {
      await page.mouse.move(x, 500);
      await page.keyboard.press(key);
      await settle();
      await page.mouse.click(x, 500);
      await settle();
      await page.keyboard.press('Escape');
      await settle();
    }
    await rest(page);
    await checkpoint('placed');
  }
};
