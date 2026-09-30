import {place} from '../lib/ui.mjs';
// Undo and redo an object creation with the toolbar buttons.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await place(page, settle, 'Sticky note', 1000, 650, 'Undo me');
    await page.locator('[aria-description="Undo"]').click();
    await checkpoint('undone');
    await page.locator('[aria-description="Redo"]').click();
    await checkpoint('redone');
  }
};
