import {rest} from '../lib/ui.mjs';
// A pasted table has a head, columns and rows of its own: editing a cell of
// the copy leaves the original's cells as they were.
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
    await page.mouse.dblclick(440, 360);
    await settle();
    await page.keyboard.type('Original');
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(401, 301);
    await settle();
    await page.keyboard.press('ControlOrMeta+c');
    await settle();
    await page.keyboard.press('ControlOrMeta+v');
    await settle();
    await rest(page);
    await checkpoint('pasted');
    await page.mouse.dblclick(540, 420);
    await settle();
    await page.keyboard.type('Copy');
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(1200, 850);
    await rest(page);
    await checkpoint('copy-edited');
  }
};
