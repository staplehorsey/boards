import {rest} from '../lib/ui.mjs';
// Tables at each text size: how tall their rows and how wide their padding.
const STEPS = [-2, -1, 0, 1, 2, 3];
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(700, 500);
    await page.keyboard.press('w');
    await settle();
    const press = async description => {
      const button = page.locator(`button[aria-description="${description}"]`).first();
      if (!(await button.count())) return;
      await button.evaluate(el => el.click());
      await settle();
    };
    let i = 0;
    for (const steps of STEPS) {
      const x = 100 + (i % 3) * 420, y = 120 + Math.floor(i / 3) * 330;
      i++;
      await page.keyboard.press('e');
      await settle();
      await page.getByText('Table', {exact: true}).first().click();
      await settle();
      await page.mouse.move(x, y);
      await settle();
      await page.mouse.click(x, y);
      await settle();
      await page.keyboard.press('Escape');
      await settle();
      await page.mouse.click(1380, 440);
      await settle();
      await page.mouse.click(x + 20, y + 20);
      await settle();
      for (let n = 0; n < Math.abs(steps); n++) await press(steps < 0 ? 'Decrease text size' : 'Increase text size');
    }
    await page.mouse.click(1380, 440);
    await page.mouse.move(1380, 960);
    await rest(page);
    await checkpoint('sizes');
  }
};
