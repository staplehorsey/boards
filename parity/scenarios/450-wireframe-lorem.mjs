import {rest} from '../lib/ui.mjs';
// The wireframe placeholder text, as words and as blocks. Its text starts at a
// random paragraph, so only the structure is compared.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(700, 500);
    await page.keyboard.press('w');
    await settle();
    for (const [name, x, y] of [['Text, lorem', 150, 200], ['Text, block', 150, 500]]) {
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
    await page.mouse.move(1000, 900);
    await rest(page);
    await checkpoint('lorem', {doc: false, png: false});
  }
};
