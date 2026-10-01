import {drawWith, rest} from '../lib/ui.mjs';
// defmod-shift-d saves the selected shape's style as the default; the next
// shape drawn takes it.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [600, 400], [760, 500]);
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(680, 410);
    await settle();
    await page.waitForTimeout(400);
    await page.locator('[data-wc="contextbar"] [aria-label="color"]').first().click();
    await settle();
    await page.locator('[data-wc="contextbar"] [aria-label="Blue"]').first().click();
    await settle();
    await page.keyboard.press('ControlOrMeta+Shift+D');
    await settle();
    await checkpoint('saved');
    await drawWith(page, settle, 'Diagram shapes', [900, 400], [1060, 500]);
    await rest(page);
    await checkpoint('next-shape');
  }
};
