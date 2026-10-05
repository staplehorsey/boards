import {rest} from '../lib/ui.mjs';
// The freehand Selector draws a dashed lasso and selects the strokes it
// encloses or crosses on release.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.keyboard.press('h');
    await settle();
    await page.mouse.move(500, 500);
    await page.mouse.down();
    await page.mouse.move(600, 420, {steps: 6});
    await page.mouse.move(700, 520, {steps: 6});
    await page.mouse.up();
    await settle();
    await page.mouse.move(900, 500);
    await page.mouse.down();
    await page.mouse.move(1000, 600, {steps: 6});
    await page.mouse.up();
    await settle();
    await page.keyboard.press('s');
    await settle();
    await page.mouse.move(430, 350);
    await page.mouse.down();
    await page.mouse.move(780, 350, {steps: 8});
    await page.mouse.move(780, 650, {steps: 8});
    await page.mouse.move(430, 650, {steps: 8});
    await rest(page);
    await checkpoint('lasso-drawing', {doc: false});
    await page.mouse.up();
    await settle();
    await page.mouse.move(700, 850);
    await rest(page);
    await checkpoint('selected', {doc: false});
  }
};
