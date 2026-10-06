import {rest} from '../lib/ui.mjs';
// Wireframe rectangle, circle, image, avatar and video, each placed by its key.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(700, 500);
    await page.keyboard.press('w');
    await settle();
    const place = async (key, x, y) => {
      await page.keyboard.press(key);
      await settle();
      await page.mouse.move(x, y);
      await settle();
      await page.mouse.click(x, y);
      await settle();
      await page.keyboard.press('Escape');
      await settle();
      await page.keyboard.press('Escape');
      await settle();
    };
    await place('r', 300, 250);
    await place('o', 650, 250);
    await place('g', 300, 550);
    await place('v', 650, 550);
    await page.mouse.move(1000, 850);
    await rest(page);
    await checkpoint('shapes');
  }
};
