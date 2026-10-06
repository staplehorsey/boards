import {place} from '../lib/ui.mjs';
// Copy as SVG from the object menu's Copy as submenu puts the picture on the
// clipboard and says so in a snackbar.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await place(page, settle, 'Sticky note', 700, 500, 'First');
    await page.mouse.click(400, 300);
    await settle();
    await page.mouse.click(820, 620, {button: 'right'});
    await settle();
    await page.locator('[role="menuitem"]', {hasText: 'Copy as'}).first().hover();
    await page.waitForTimeout(400);
    await page.locator('[role="menuitem"]', {hasText: /^SVG$/}).first().click();
    await page.waitForTimeout(300);
    await checkpoint('copied', {doc: false});
  }
};
