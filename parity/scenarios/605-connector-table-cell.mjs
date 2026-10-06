import {rest} from '../lib/ui.mjs';
// The connector tool over a table: the cell under the pointer is outlined
// and a connector dragged from it attaches to that cell, not the table.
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
    await page.keyboard.press('Escape');
    await settle();
    await page.locator('[aria-description="Connector"]').first().click();
    await settle();
    await page.mouse.move(540, 360, {steps: 3});
    await rest(page);
    await checkpoint('hover-cell');
    await page.mouse.down();
    await page.mouse.move(700, 520, {steps: 6});
    await page.mouse.move(900, 600, {steps: 6});
    await page.mouse.up();
    await settle();
    await page.mouse.move(1000, 900);
    await rest(page);
    await checkpoint('connected');
  }
};
