import {rest} from '../lib/ui.mjs';
// Commenting on a sticky: the bar's comment button opens a comment box.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.click(1200, 800);
    await page.keyboard.press('n');
    await settle();
    await page.mouse.click(600, 400);
    await settle();
    await page.keyboard.type('Needs review');
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(1200, 800);
    await rest(page);
    await checkpoint('sticky', {doc: false});
    await page.locator('[aria-description="Add comment"]').first().click();
    await settle();
    await rest(page);
    await checkpoint('box', {doc: false});
    await page.keyboard.type('Looks good to me');
    await settle();
    await checkpoint('typed', {doc: false});
    await page.locator('[data-wc="comment-save-button"]').click();
    await settle();
    await page.mouse.move(1200, 800);
    await rest(page);
    await checkpoint('sent');
  }
};
