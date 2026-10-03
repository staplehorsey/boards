import {place, rest} from '../lib/ui.mjs';
// The bar's block menu turns a sticky's text into a numbered list, then a checklist.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await place(page, settle, 'Sticky note', 600, 450, 'First');
    await page.locator('[aria-description="More block types"]').first().click();
    await settle();
    await page.getByText('Numbered list', {exact: true}).first().click();
    await settle();
    await rest(page);
    await checkpoint('numbered');
    await page.locator('[aria-description="More block types"]').first().click();
    await settle();
    await page.getByText('Checklist', {exact: true}).first().click();
    await settle();
    await rest(page);
    await checkpoint('checklist');
  }
};
