import {rest} from '../lib/ui.mjs';
// Shape shortcuts pick a shape type; a click places it: o ellipse, d diamond,
// u pill.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    for (const [key, x] of [['o', 400], ['d', 700], ['u', 1000]]) {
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
