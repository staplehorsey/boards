import {drawWith, rest} from '../lib/ui.mjs';
// The context bar's Rename button on a section edits its name, as Enter does.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Section', [500, 300], [900, 600]);
    await page.keyboard.press('Escape');
    await settle();
    await page.waitForTimeout(300);
    await page.mouse.click(510, 292);
    await settle();
    await rest(page);
    await checkpoint('selected', {doc: false});
    await page.locator('[data-wc="contextbar"] [aria-description="Rename"]').first().click();
    await settle();
    await page.keyboard.type('Plan');
    await settle();
    await checkpoint('typing', {doc: false});
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('renamed');
  }
};
