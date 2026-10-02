import {rest} from '../lib/ui.mjs';
// More shape shortcuts: p parallelogram, g triangle, f hexagon.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    for (const [key, x] of [['p', 400], ['g', 700], ['f', 1000]]) {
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
