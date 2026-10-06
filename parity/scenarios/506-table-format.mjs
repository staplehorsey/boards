import {rest} from '../lib/ui.mjs';
// Formatting a table's cells: the header is bold of itself; a cell's
// alignment, colors and marks are its own.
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
    await page.mouse.dblclick(440, 320);
    await settle();
    await page.keyboard.type('Head');
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.dblclick(440, 360);
    await settle();
    await page.keyboard.type('Body');
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(1000, 900);
    await rest(page);
    await checkpoint('typed');
    await page.mouse.click(440, 360);
    await settle();
    await page.mouse.click(440, 360);
    await settle();
    const press = async description => {
      await page.locator(`button[aria-description="${description}"]`).first().evaluate(el => el.click());
      await settle();
    };
    await press('Bold');
    await press('Center horizontally');
    await press('Fill');
    await page.mouse.move(1000, 900);
    await rest(page);
    await checkpoint('formatted');
    await page.mouse.click(540, 360);
    await settle();
    await page.mouse.click(540, 360);
    await settle();
    await press('Italic');
    await press('Align to right');
    await page.mouse.move(1000, 900);
    await rest(page);
    await checkpoint('formatted-other');
  }
};
