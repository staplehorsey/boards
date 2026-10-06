import {rest} from '../lib/ui.mjs';
// The wireframe components that are made of several parts: the mobile and
// vertical tabs, a table and an empty input.
const ITEMS = [
  ['Tabs, mobile', 500, 180], ['Tabs, vertical', 150, 400],
  ['Table', 500, 400], ['Text input', 150, 850]
];
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(700, 500);
    await page.keyboard.press('w');
    await settle();
    for (const [name, x, y] of ITEMS) {
      await page.keyboard.press('e');
      await settle();
      await page.getByText(name, {exact: true}).first().click();
      await settle();
      await page.mouse.move(x, y);
      await settle();
      await page.mouse.click(x, y);
      await settle();
      await page.keyboard.press('Escape');
      await settle();
      await page.keyboard.press('Escape');
      await settle();
    }
    await page.mouse.move(1000, 950);
    await rest(page);
    await checkpoint('more');
  }
};
