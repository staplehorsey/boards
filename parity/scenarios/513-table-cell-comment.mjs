import {rest} from '../lib/ui.mjs';
// A comment on a table's cell: the bar's Add comment on a selected cell opens a
// box beside the cell with a badge at its bottom left; posting it leaves the
// badge on the cell. The thread is attached to [row-id col-id].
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
    await page.mouse.click(450, 360);
    await settle();
    await page.mouse.click(745, 230);
    await settle();
    await page.mouse.move(1000, 900);
    await rest(page);
    await checkpoint('composer');
    await page.keyboard.type('Cell remark');
    await settle();
    await page.getByRole('button', {name: 'Comment', exact: true}).click();
    await settle();
    await page.mouse.move(1000, 900);
    await rest(page);
    await checkpoint('posted');
    await page.mouse.click(900, 700);
    await settle();
    await rest(page);
    await checkpoint('badge');
  }
};
