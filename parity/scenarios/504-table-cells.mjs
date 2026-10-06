import {rest} from '../lib/ui.mjs';
// A table's cells: a click on a cell of the selected table selects it, shift
// extends the selection over a range, and a click elsewhere ends it.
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
    await page.mouse.move(1000, 900);
    await rest(page);
    await checkpoint('table');
    await page.mouse.click(450, 360);
    await settle();
    await page.mouse.move(1000, 900);
    await rest(page);
    await checkpoint('cell');
    await page.mouse.click(550, 400);
    await settle();
    await page.mouse.move(1000, 900);
    await rest(page);
    await checkpoint('other-cell');
    await page.keyboard.down('Shift');
    await page.mouse.click(650, 420);
    await page.keyboard.up('Shift');
    await settle();
    await page.mouse.move(1000, 900);
    await rest(page);
    await checkpoint('range');
    await page.mouse.click(1000, 700);
    await settle();
    await rest(page);
    await checkpoint('deselected');
  }
};
