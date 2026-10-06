import {rest} from '../lib/ui.mjs';
// Every remaining wireframe component, picked from the Components picker and
// placed on the canvas.
const ITEMS = [
  ['Link', 150, 180], ['Line', 480, 180], ['Annotation', 800, 180], ['Checkbox', 1100, 180],
  ['Radio button', 150, 330], ['Dropdown', 480, 330], ['Tabs', 800, 330], ['Textarea', 1100, 330],
  ['Slider', 480, 480], ['Progress bar', 800, 480], ['Overlay', 1100, 480],
  ['Switch', 150, 700], ['Tooltip', 480, 700], ['Stars', 800, 700], ['Map', 1100, 700],
  ['Tag', 150, 880]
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
    await checkpoint('all');
  }
};
