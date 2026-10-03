import {place, rest} from '../lib/ui.mjs';
// The bar's list button turns a selected sticky's paragraphs into a bulleted list.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await place(page, settle, 'Sticky note', 600, 450, 'First');
    await page.locator('[aria-description="Bulleted list"]').first().click();
    await settle();
    await rest(page);
    await checkpoint('listed');
  }
};
