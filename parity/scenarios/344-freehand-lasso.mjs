import {rest} from '../lib/ui.mjs';
// The stroke shows while it is drawn, and the lasso (key s in the freehand
// toolbar) draws a dashed line while the pointer is down, then selects the
// strokes it encloses (o6 :freehand/lasso, YPg, objects-in-path).
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.keyboard.press('h');
    await settle();
    // Two strokes: the first is drawn with the pointer still down at a checkpoint.
    await page.mouse.move(400, 300);
    await page.mouse.down();
    await page.mouse.move(500, 380, {steps: 8});
    await page.mouse.move(600, 320, {steps: 8});
    await rest(page);
    await checkpoint('drawing', {doc: false});
    await page.mouse.up();
    await settle();
    await page.mouse.move(800, 600);
    await page.mouse.down();
    await page.mouse.move(900, 680, {steps: 8});
    await page.mouse.move(1000, 620, {steps: 8});
    await page.mouse.up();
    await settle();
    await page.keyboard.press('s');
    await settle();
    // A loop around the first stroke only.
    await page.mouse.move(350, 250);
    await page.mouse.down();
    await page.mouse.move(650, 250, {steps: 6});
    await page.mouse.move(650, 450, {steps: 6});
    await page.mouse.move(350, 450, {steps: 6});
    await page.mouse.move(350, 280, {steps: 6});
    await rest(page);
    await checkpoint('lasso', {doc: false});
    await page.mouse.up();
    await settle();
    await page.mouse.move(700, 800);
    await rest(page);
    await checkpoint('selected');
  }
};
