import {rest} from '../lib/ui.mjs';
// Inside an entered group, two of its objects group into a group of their
// own; with nothing grouped selected, ungrouping ungroups the entered group.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.click(1200, 800);
    await page.keyboard.press('ControlOrMeta+a');
    await settle();
    await page.keyboard.press('ControlOrMeta+g');
    await settle();
    await page.keyboard.press('Enter');
    await settle();
    // The shape (696,252 192x96 on the board) and the sticky (324,252 240x240).
    await page.mouse.click(792, 348);
    await settle();
    await page.keyboard.down('Shift');
    await page.mouse.click(444, 420);
    await page.keyboard.up('Shift');
    await settle();
    await page.keyboard.press('ControlOrMeta+g');
    await settle();
    await rest(page);
    await checkpoint('inner-group');
    await page.mouse.click(465, 648);
    await settle();
    await page.keyboard.press('ControlOrMeta+Shift+g');
    await settle();
    await rest(page);
    await checkpoint('ungrouped-active');
  }
};
