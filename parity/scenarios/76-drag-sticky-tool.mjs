import {rest} from '../lib/ui.mjs';
// Dragging the sticky note tool from the toolbar onto the board adds a note
// at the drop and starts editing it.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    // The sticky note tool's icon on the toolbar.
    const x = 42, y = 293;
    await page.mouse.move(x, y);
    await settle();
    await page.waitForTimeout(300);
    await page.mouse.down();
    await page.mouse.move(x + 10, y + 2, {steps: 3});
    await settle();
    await page.mouse.move(700, 500, {steps: 20});
    await settle();
    await rest(page);
    await checkpoint('dragging', {doc: false});
    await page.mouse.up();
    await settle();
    await page.keyboard.type('Dropped');
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(300, 850);
    await rest(page);
    await checkpoint('dropped');
  }
};
