import {rest} from '../lib/ui.mjs';
// The eraser (key e in the freehand toolbar) cuts away the part of a stroke
// it passes over, and a stroke it covers entirely goes; undo brings it back
// (board.freehand.state.eraser: Pah, Lah, Rah).
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.keyboard.press('h');
    await settle();
    await page.mouse.move(400, 400);
    await page.mouse.down();
    await page.mouse.move(600, 400, {steps: 10});
    await page.mouse.move(800, 450, {steps: 10});
    await page.mouse.up();
    await settle();
    await page.mouse.move(400, 600);
    await page.mouse.down();
    await page.mouse.move(450, 640, {steps: 4});
    await page.mouse.up();
    await settle();
    await page.keyboard.press('e');
    await settle();
    // Across the first stroke's middle.
    await page.mouse.move(600, 360);
    await page.mouse.down();
    await page.mouse.move(600, 440, {steps: 8});
    await page.mouse.up();
    await settle();
    await page.mouse.move(700, 800);
    await rest(page);
    await checkpoint('cut');
    // Over the whole of the second stroke.
    await page.mouse.move(380, 590);
    await page.mouse.down();
    await page.mouse.move(470, 660, {steps: 10});
    await page.mouse.up();
    await settle();
    await page.mouse.move(700, 800);
    await rest(page);
    await checkpoint('deleted');
    await page.keyboard.press('Control+z');
    await settle();
    await rest(page);
    await checkpoint('undone');
  }
};
