import {rest} from '../lib/ui.mjs';
// The link bar's Edit link opens a field with the address; saving changes it.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.click(1200, 800);
    await page.keyboard.press('k');
    await settle();
    await page.keyboard.type('example.com/page');
    await page.keyboard.press('Enter');
    await settle();
    await page.mouse.move(1200, 800);
    await page.locator('[aria-description="Edit link"]').first().click();
    await settle();
    await rest(page);
    await checkpoint('open', {doc: false});
    await page.keyboard.press('ControlOrMeta+a');
    await page.keyboard.type('https://boards.example.org/other');
    await settle();
    await checkpoint('typed', {doc: false});
    await page.keyboard.press('Enter');
    await settle();
    await rest(page);
    await checkpoint('saved');
  }
};
