import {rest} from '../lib/ui.mjs';
// A label added from the context bar goes over the component, and is typed in.
const ITEMS = [['Text input', 100, 120], ['Checkbox', 500, 120], ['Slider', 900, 120], ['Dropdown', 100, 320], ['Textarea', 500, 320], ['Progress bar', 900, 320], ['Radio button', 100, 520]];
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
      await page.mouse.click(1380, 440);
      await settle();
      await page.mouse.click(x + 10, y + 8);
      await settle();
      await page.locator('button[aria-description="Add label"]').first().evaluate(el => el.click());
      await settle();
      await page.keyboard.type('Email');
      await settle();
      await page.keyboard.press('Escape');
      await settle();
    }
    await page.mouse.click(1380, 440);
    await rest(page);
    await checkpoint('labels');
  }
};
