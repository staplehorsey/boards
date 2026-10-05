import {rest} from '../lib/ui.mjs';
// A stroke shows as it is drawn, smoothed as it grows; the marker's is
// see-through.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.keyboard.press('h');
    await settle();
    await page.mouse.move(500, 500);
    await page.mouse.down();
    await page.mouse.move(600, 380, {steps: 8});
    await page.mouse.move(700, 600, {steps: 8});
    await page.mouse.move(800, 450, {steps: 6});
    await rest(page);
    await checkpoint('pen-drawing', {doc: false});
    await page.mouse.up();
    await settle();
    await rest(page);
    await checkpoint('pen-drawn');
    await page.locator('[aria-description="Highlighter"], [aria-label="Highlighter"]').first().click();
    await settle();
    await page.mouse.move(900, 500);
    await page.mouse.down();
    await page.mouse.move(1000, 600, {steps: 6});
    await page.mouse.move(1100, 520, {steps: 6});
    await rest(page);
    await checkpoint('marker-drawing', {doc: false});
    await page.mouse.up();
    await settle();
    await page.mouse.move(700, 850);
    await rest(page);
    await checkpoint('marker-drawn');
  }
};
