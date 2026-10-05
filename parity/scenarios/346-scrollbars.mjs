import {place, rest} from '../lib/ui.mjs';
// The board's scrollbars show when the content reaches past the view; the
// thumbs sit and size by how much of the content is in view, and dragging one
// pans (board.viewport.scrollbar).
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await place(page, settle, 'Sticky note', 300, 300);
    await place(page, settle, 'Sticky note', 1000, 700);
    await page.mouse.click(1300, 150);
    await settle();
    await page.keyboard.down('Control');
    for (let i = 0; i < 4; i++) {
      await page.mouse.wheel(0, -200);
      await settle();
    }
    await page.keyboard.up('Control');
    await page.mouse.move(700, 500);
    await page.mouse.wheel(0, 50);
    await settle();
    await rest(page);
    await checkpoint('scrollbars', {doc: false});
    // Drag the bottom thumb to the right.
    await page.mouse.move(800, 994);
    await page.mouse.down();
    await page.mouse.move(900, 994, {steps: 6});
    await settle();
    await rest(page);
    await checkpoint('dragging', {doc: false});
    await page.mouse.up();
    await settle();
    await page.mouse.move(700, 500);
    await rest(page);
    await checkpoint('dragged', {doc: false});
  }
};
