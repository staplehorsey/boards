import {rest} from '../lib/ui.mjs';
// The mouse wheel pans the board (shift: sideways); with ctrl/cmd it zooms
// around the pointer. Over the toolbar it doesn't move the board.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(700, 500);
    await page.mouse.wheel(0, 100);
    await settle();
    await page.mouse.wheel(0, 100);
    await settle();
    await rest(page);
    await checkpoint('scrolled-down', {doc: false});
    await page.keyboard.down('Shift');
    await page.mouse.wheel(0, -100);
    await page.keyboard.up('Shift');
    await settle();
    await rest(page);
    await checkpoint('scrolled-sideways', {doc: false});
    await page.keyboard.down('Control');
    await page.mouse.wheel(0, -100);
    await settle();
    await page.mouse.wheel(0, -100);
    await page.keyboard.up('Control');
    await settle();
    await rest(page);
    await checkpoint('zoomed-in', {doc: false});
    await page.mouse.move(42, 400);
    await page.mouse.wheel(0, 100);
    await settle();
    await rest(page);
    await checkpoint('over-toolbar', {doc: false});
  }
};
