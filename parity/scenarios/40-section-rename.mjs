import {drawWith, rest} from '../lib/ui.mjs';
// Enter on a selected section edits its name.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Section', [500, 300], [900, 600]);
    await page.keyboard.press('Escape');
    await settle();
    // The label is drawn a moment after the section; clicking earlier misses it.
    await page.waitForTimeout(300);
    await page.mouse.click(510, 292);
    await settle();
    await page.keyboard.press('Enter');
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
