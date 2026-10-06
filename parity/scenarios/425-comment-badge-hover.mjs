import {rest} from '../lib/ui.mjs';
// A comment's badge lights up under the pointer.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.waitForTimeout(1500);
    await page.mouse.click(1200, 800);
    await page.keyboard.press('n');
    await settle();
    await page.mouse.click(600, 400);
    await settle();
    await page.keyboard.type('Sticky');
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(600, 450);
    await settle();
    await page.locator('[aria-description="Add comment"]').first().click();
    await settle();
    await page.keyboard.type('Hi');
    await settle();
    await page.locator('[data-wc="comment-save-button"]').click();
    await settle();
    await page.mouse.click(1200, 900);
    await settle();
    await page.mouse.move(1200, 900);
    await rest(page);
    await checkpoint('resting', {doc: false});
    await page.mouse.move(840, 396);
    await settle();
    await page.waitForTimeout(500);
    await checkpoint('hover', {doc: false});
  }
};
