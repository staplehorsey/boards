import {place, rest} from '../lib/ui.mjs';
// Scattered sticky notes selected together are laid out in a grid by the
// multi-selection bar's "Distribute grid".
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await place(page, settle, 'Sticky note', 500, 300, 'A');
    await place(page, settle, 'Sticky note', 900, 380, 'B');
    await place(page, settle, 'Sticky note', 640, 640, 'C');
    await place(page, settle, 'Sticky note', 1150, 700, 'D');
    await page.mouse.click(1350, 200);
    await page.keyboard.press('ControlOrMeta+a');
    await settle();
    await rest(page);
    await checkpoint('selected', {doc: false});
    await page.locator('[aria-description="Distribute grid"]').click();
    await settle();
    await rest(page);
    await checkpoint('grid');
  }
};
