import {rest} from '../lib/ui.mjs';
// A duplicated card has its own task item: editing the copy's title leaves
// the original's alone.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.locator('[aria-description="Card mode"]').first().click();
    await settle();
    await page.mouse.dblclick(400, 300);
    await settle();
    await page.keyboard.type('Original');
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('ControlOrMeta+d');
    await settle();
    await page.mouse.move(1200, 850);
    await rest(page);
    await checkpoint('duplicated');
    await page.keyboard.press('Enter');
    await settle();
    await page.keyboard.type(' (copy)');
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(1200, 850);
    await rest(page);
    await checkpoint('copy-edited');
  }
};
