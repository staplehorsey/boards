import {rest} from '../lib/ui.mjs';
// Annotations numbered from the context bar, and one placed after them.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(700, 500);
    await page.keyboard.press('w');
    await settle();
    for (const [x, y, text] of [[600, 300, 'First'], [900, 300, 'Second'], [600, 600, '']]) {
      await page.keyboard.press('a');
      await settle();
      await page.mouse.move(x, y);
      await settle();
      await page.mouse.click(x, y);
      await settle();
      if (text) await page.keyboard.type(text);
      await page.keyboard.press('Escape');
      await settle();
    }
    for (const [x, y] of [[560, 300], [860, 300], [560, 600]]) {
      await page.mouse.click(1380, 440);
      await settle();
      await page.mouse.click(x, y);
      await settle();
      await page.locator('button[aria-description="Show Annotation Number"]').first().evaluate(el => el.click());
      await settle();
    }
    await page.mouse.click(1380, 440);
    await settle();
    await page.keyboard.press('a');
    await settle();
    await page.mouse.move(900, 600);
    await settle();
    await page.mouse.click(900, 600);
    await settle();
    await page.keyboard.type('Fourth');
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(1380, 440);
    await rest(page);
    await checkpoint('numbers');
  }
};
