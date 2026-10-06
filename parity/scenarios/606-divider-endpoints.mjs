import {rest} from '../lib/ui.mjs';
// A selected line (l) shows a handle at each end. Dragging one moves that end
// (the other stays); shift keeps the line at a multiple of 45 degrees; Escape
// puts the end back.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(800, 400);
    await page.keyboard.press('l');
    await settle();
    await page.mouse.click(800, 400);
    await settle();
    await page.mouse.move(1000, 700);
    await rest(page);
    await checkpoint('selected');
    await page.mouse.move(1040, 400);
    await page.mouse.down();
    await page.mouse.move(1040, 450, {steps: 5});
    await page.mouse.move(1000, 520, {steps: 5});
    await rest(page);
    await checkpoint('dragging');
    await page.mouse.up();
    await settle();
    await page.mouse.move(1000, 800);
    await rest(page);
    await checkpoint('moved');
    await page.keyboard.press('ControlOrMeta+z');
    await settle();
    await page.mouse.move(1000, 800);
    await rest(page);
    await checkpoint('undone');
    await page.keyboard.press('ControlOrMeta+Shift+z');
    await settle();
    await page.mouse.move(800, 400);
    await page.mouse.down();
    await page.keyboard.down('Shift');
    await page.mouse.move(760, 440, {steps: 5});
    await page.mouse.move(700, 430, {steps: 5});
    await page.mouse.up();
    await page.keyboard.up('Shift');
    await settle();
    await page.mouse.move(1000, 800);
    await rest(page);
    await checkpoint('shift-moved');
    await page.mouse.move(1000, 520);
    await page.mouse.down();
    await page.mouse.move(1100, 600, {steps: 5});
    await page.keyboard.press('Escape');
    await page.mouse.up();
    await settle();
    await page.mouse.move(1000, 800);
    await rest(page);
    await checkpoint('cancelled');
  }
};
