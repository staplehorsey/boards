import {rest} from '../lib/ui.mjs';
// A table's context bar: its head styles, its text size and its color.
const HEADS = ['Table with plain header', 'Table with contrasting header', 'Table with alternating rows',
  'Table without header', 'Filled table without header'];
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(700, 500);
    await page.keyboard.press('w');
    await settle();
    const place = async (x, y) => {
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
    };
    const press = async description => {
      await page.locator(`button[aria-description="${description}"]`).first().evaluate(el => el.click());
      await settle();
    };
    let i = 0;
    for (const head of HEADS) {
      const x = 100 + (i % 3) * 420, y = 120 + Math.floor(i / 3) * 260;
      i++;
      await place(x, y);
      if (i === 1) await checkpoint('selected');
      await press(head);
      if (i === 4) await checkpoint('filled-selected');
    }
    await place(100 + (i % 3) * 420, 120 + Math.floor(i / 3) * 260);
    await press('Increase text size');
    await page.mouse.click(1380, 440);
    await page.mouse.move(1380, 960);
    await rest(page);
    await checkpoint('tables');
  }
};
