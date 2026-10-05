import {rest} from '../lib/ui.mjs';
// A double click on an object in nested groups selects one group further in;
// a double click on the empty board leaves the entered group.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    // Group the shape and the sticky, then group everything.
    await page.mouse.click(792, 348);
    await settle();
    await page.keyboard.down('Shift');
    await page.mouse.click(444, 420);
    await page.keyboard.up('Shift');
    await settle();
    await page.keyboard.press('ControlOrMeta+g');
    await settle();
    await page.mouse.click(1200, 800);
    await page.keyboard.press('ControlOrMeta+a');
    await settle();
    await page.keyboard.press('ControlOrMeta+g');
    await settle();
    await page.mouse.click(1200, 800);
    await settle();
    await page.mouse.dblclick(792, 348);
    await settle();
    await rest(page);
    await checkpoint('inner-group', {doc: false});
    await page.mouse.dblclick(1200, 800);
    await settle();
    await rest(page);
    await checkpoint('left-group', {doc: false});
  }
};
