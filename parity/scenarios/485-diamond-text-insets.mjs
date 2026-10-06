import {rest} from '../lib/ui.mjs';
// A diamond keeps its text a quarter of its height from the top and bottom
// edges (the other shapes 4px): one diamond's text aligned to the top, another's
// to the bottom.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    for (const [x, tip] of [[450, 'Align to top'], [850, 'Align to bottom']]) {
      await page.mouse.move(x, 500);
      await page.keyboard.press('d');
      await settle();
      await page.mouse.click(x, 500);
      await settle();
      await page.keyboard.type('Top and bottom');
      await settle();
      await page.locator('[aria-description="Text options"]').first().click();
      await settle();
      await page.locator(`[aria-description="${tip}"]`).first().click();
      await settle();
      await page.keyboard.press('Escape');
      await settle();
      await page.keyboard.press('Escape');
      await settle();
    }
    await page.mouse.move(300, 800);
    await rest(page);
    await checkpoint('aligned');
  }
};
