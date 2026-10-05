import {rest} from '../lib/ui.mjs';
// With a group selected, a ctrl/cmd click on one of its objects keeps the
// group selected (a selected group keeps the selection, cEc); dragging an
// object of the selected group moves the whole group.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.click(792, 348);
    await settle();
    await page.keyboard.down('Shift');
    await page.mouse.click(444, 420);
    await page.keyboard.up('Shift');
    await settle();
    await page.keyboard.press('ControlOrMeta+g');
    await settle();
    await page.mouse.click(1200, 800);
    await settle();
    await page.mouse.click(792, 348);
    await settle();
    await page.keyboard.down('ControlOrMeta');
    await page.mouse.click(444, 420);
    await page.keyboard.up('ControlOrMeta');
    await settle();
    await rest(page);
    await checkpoint('defmod-click', {doc: false});
    await page.mouse.move(444, 420);
    await page.mouse.down();
    await page.mouse.move(474, 440, {steps: 6});
    await page.mouse.move(504, 460, {steps: 6});
    await page.mouse.up();
    await settle();
    await rest(page);
    await checkpoint('dragged');
  }
};
