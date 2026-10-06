import {rest} from '../lib/ui.mjs';
// What a table's rows and columns can do: sorted by a column, a row and a
// column removed, and a row inserted from the cells' menu.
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
    for (const [x, y, text] of [[440, 320, 'Name'], [440, 360, 'b'], [440, 400, 'a'], [540, 360, 'x'], [540, 400, 'y']]) {
      await page.mouse.dblclick(x, y);
      await settle();
      await page.keyboard.type(text);
      await page.keyboard.press('Escape');
      await settle();
    }
    const press = async description => {
      await page.locator(`button[aria-description="${description}"]`).first().evaluate(el => el.click());
      await settle();
    };
    await page.mouse.click(450, 360);
    await settle();
    await page.mouse.click(450, 280);
    await settle();
    await press('Sort ascending');
    await page.mouse.move(1000, 900);
    await rest(page);
    await checkpoint('sorted');
    await page.mouse.click(380, 400);
    await settle();
    await press('Remove row');
    await page.mouse.move(1000, 900);
    await rest(page);
    await checkpoint('row-removed');
    await page.mouse.click(450, 360);
    await settle();
    await page.mouse.click(450, 360, {button: 'right'});
    await settle();
    await page.getByText('Insert row above', {exact: true}).click();
    await settle();
    await page.mouse.move(1000, 900);
    await rest(page);
    await checkpoint('row-inserted');
    await page.mouse.click(550, 280);
    await settle();
    await press('Remove column');
    await page.mouse.move(1000, 900);
    await rest(page);
    await checkpoint('column-removed');
  }
};
