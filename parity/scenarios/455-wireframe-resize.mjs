import {rest} from '../lib/ui.mjs';
// Wireframe components resized from their right edge keep the width they are
// given and stop sizing themselves to their text; an annotation's arrow
// follows its box, and dragging a tag only moves it.
const ITEMS = [
  ['Button', 300, 300, 388, 320], ['Link', 600, 300, 633, 312], ['Checkbox', 800, 300, 902, 316],
  ['Dropdown', 300, 450, 492, 470], ['Tabs', 600, 450, 647, 474], ['Textarea', 800, 450, 992, 494],
  ['Tooltip', 300, 600, 368, 619], ['Annotation', 600, 650, 580, 698], ['Tag', 800, 600, 847, 615]
];
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(700, 500);
    await page.keyboard.press('w');
    await settle();
    for (const [name, x, y, hx, hy] of ITEMS) {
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
      await page.mouse.move(hx, hy);
      await page.mouse.down();
      await page.mouse.move(hx + 60, hy, {steps: 5});
      await page.mouse.up();
      await settle();
      await page.keyboard.press('Escape');
      await settle();
    }
    await page.mouse.move(1000, 950);
    await rest(page);
    await checkpoint('resized');
  }
};
