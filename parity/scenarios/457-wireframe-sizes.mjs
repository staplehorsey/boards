import {rest} from '../lib/ui.mjs';
// The size buttons on a component's context bar: two steps up, then four
// steps down.
const ITEMS = [
  ['Button', 100, 120], ['Tag', 500, 120], ['Checkbox', 900, 120],
  ['Radio button', 100, 320], ['Text input', 500, 320], ['Textarea', 900, 320],
  ['Dropdown', 100, 520], ['Tabs', 500, 520], ['Tooltip', 900, 520],
  ['Switch', 100, 720], ['Slider', 500, 720], ['Progress bar', 900, 720]
];
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(700, 500);
    await page.keyboard.press('w');
    await settle();
    const select = async (x, y) => {
      await page.mouse.click(1350, 400);
      await settle();
      await page.mouse.click(x + 10, y + 8);
      await settle();
    };
    const press = async (description, times) => {
      for (let i = 0; i < times; i++) {
        const button = page.locator(`button[aria-description="${description}"]`).first();
        await button.waitFor({timeout: 1500}).catch(() => {});
        // (Past the smallest size the button is disabled and has no tooltip.)
        if (!(await button.count())) break;
        await button.evaluate(el => el.click());
        await settle();
      }
    };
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
    }
    // From the default size up and down through every size.
    const steps = [['m', null, 0], ['l0', 'Increase size', 1], ['l1', 'Increase size', 1], ['l2', 'Increase size', 1],
                   ['s', 'Decrease size', 4], ['xs', 'Decrease size', 1]];
    for (const [name, description, times] of steps) {
      if (description) {
        for (const [, x, y] of ITEMS) {
          await select(x, y);
          await press(description, times);
        }
      }
      await page.mouse.click(1350, 400);
      await rest(page);
      await checkpoint(name);
    }
  }
};
