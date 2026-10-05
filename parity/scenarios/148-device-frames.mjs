import {tool, rest} from '../lib/ui.mjs';
// The wireframe Frames tool lists the device frames; their numbers place
// a window, phones, a tablet and a watch.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(900, 600);
    await page.keyboard.press('w');
    await settle();
    await tool(page, 'Frames');
    await settle();
    await page.mouse.move(900, 600);
    await rest(page);
    await checkpoint('picker', {doc: false});
    const place = async (key, x, y) => {
      await page.keyboard.press(key);
      await settle();
      await page.mouse.move(x, y);
      await settle();
      await page.waitForTimeout(300);
      await page.mouse.click(x, y);
      await settle();
      await page.keyboard.press('Escape');
      await settle();
      await page.keyboard.press('Escape');
      await settle();
      await tool(page, 'Frames');
      await settle();
      await page.mouse.move(900, 600);
      await settle();
    };
    await place('3', 80, 70);
    await place('4', 560, 70);
    await place('6', 1000, 70);
    await place('5', 1310, 70);
    await place('2', 200, 990);
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('placed');
  }
};
