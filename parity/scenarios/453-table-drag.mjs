import {rest} from '../lib/ui.mjs';
// Dragging out a table makes the rows and columns that fit, and says how many.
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
    await settle();
    await checkpoint('dragging', {doc: false});
    await page.mouse.up();
    await settle();
    await page.mouse.move(1000, 900);
    await rest(page);
    await checkpoint('placed');
    await page.keyboard.press('Delete');
    await settle();
    await rest(page);
    await checkpoint('deleted');
    await page.keyboard.press('ControlOrMeta+z');
    await settle();
    await rest(page);
    await checkpoint('undone');
  }
};
