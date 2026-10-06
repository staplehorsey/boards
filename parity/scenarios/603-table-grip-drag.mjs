import {rest} from '../lib/ui.mjs';
// A table's grips and lines: a column grip dragged to another place moves the
// column (a line shows where it lands), the line between two columns resizes
// the first, and the line between two grips shows a plus that inserts.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(700, 500);
    await page.keyboard.press('w');
    await settle();
    await page.keyboard.press('e');
    await settle();
    await page.getByText('Table', {exact: true}).first().click();
    await settle();
    await page.mouse.move(400, 300);
    await settle();
    await page.mouse.down();
    await page.mouse.move(520, 340, {steps: 5});
    await page.mouse.move(701, 441, {steps: 5});
    await page.mouse.up();
    await settle();
    for (const [x, text] of [[440, 'A'], [540, 'B'], [640, 'C']]) {
      await page.mouse.dblclick(x, 360);
      await settle();
      await page.keyboard.type(text);
      await page.keyboard.press('Escape');
      await page.keyboard.press('Escape');
      await settle();
    }
    await page.mouse.click(450, 360);
    await settle();
    await page.mouse.click(450, 280);
    await settle();
    await page.mouse.move(496, 280);
    await rest(page);
    await checkpoint('plus', {doc: false});
    await page.mouse.move(450, 280);
    await page.mouse.down();
    await page.mouse.move(500, 285, {steps: 4});
    await page.mouse.move(640, 285, {steps: 8});
    await rest(page);
    await checkpoint('dragging', {doc: false});
    await page.mouse.up();
    await settle();
    await page.mouse.move(1000, 900);
    await rest(page);
    await checkpoint('moved');
    await page.mouse.move(380, 400);
    await page.mouse.down();
    await page.mouse.move(380, 380, {steps: 4});
    await page.mouse.move(380, 330, {steps: 6});
    await rest(page);
    await checkpoint('row-dragging', {doc: false});
    await page.mouse.up();
    await settle();
    await page.mouse.move(501, 330);
    await rest(page);
    await checkpoint('resize-line', {doc: false});
    await page.mouse.down();
    await page.mouse.move(520, 330, {steps: 4});
    await page.mouse.move(540, 330, {steps: 4});
    await rest(page);
    await page.mouse.up();
    await settle();
    await page.mouse.move(1000, 900);
    await rest(page);
    await checkpoint('resized');
  }
};
