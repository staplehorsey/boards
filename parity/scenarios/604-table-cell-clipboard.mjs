import {rest} from '../lib/ui.mjs';
// Selected cells copy as their text and paste into the cells from the
// selected one on; cut empties them.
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
    await page.keyboard.down('Shift');
    await page.mouse.click(550, 360);
    await page.keyboard.up('Shift');
    await settle();
    await page.keyboard.press('ControlOrMeta+c');
    await settle();
    await page.mouse.click(550, 400);
    await settle();
    await page.keyboard.press('ControlOrMeta+v');
    await settle();
    await page.mouse.move(1000, 900);
    await rest(page);
    await checkpoint('pasted');
    await page.mouse.click(450, 360);
    await settle();
    await page.keyboard.down('Shift');
    await page.mouse.click(550, 360);
    await page.keyboard.up('Shift');
    await settle();
    await page.keyboard.press('ControlOrMeta+x');
    await settle();
    await page.mouse.move(1000, 900);
    await rest(page);
    await checkpoint('cut');
    await page.mouse.click(450, 280);
    await settle();
    await page.mouse.click(450, 400, {button: 'right'});
    await settle();
    await checkpoint('column-menu', {doc: false});
    await page.keyboard.press('Escape');
    await page.mouse.click(380, 400);
    await settle();
    await page.mouse.click(550, 400, {button: 'right'});
    await settle();
    await checkpoint('row-menu', {doc: false});
  }
};
