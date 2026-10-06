import {rest} from '../lib/ui.mjs';
// A table: placed, a cell edited by double click (a second paragraph makes its
// row grow), Tab on to the next cell, then editing stops.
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
    await page.mouse.click(400, 300);
    await settle();
    await rest(page);
    await checkpoint('placed');
    await page.mouse.dblclick(440, 360);
    await settle();
    await page.keyboard.type('One');
    await page.keyboard.press('Enter');
    await page.keyboard.type('Two');
    await settle();
    await checkpoint('typed');
    await page.keyboard.press('Tab');
    await settle();
    await page.keyboard.type('Three');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(1000, 900);
    await rest(page);
    await checkpoint('done');
  }
};
