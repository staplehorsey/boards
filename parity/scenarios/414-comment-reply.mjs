import {rest} from '../lib/ui.mjs';
// A comment thread takes a reply, and resolving it closes the thread.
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
    await page.locator('[aria-description="Add comment"]').first().click();
    await settle();
    await page.keyboard.type('First comment');
    await page.locator('[data-wc="comment-save-button"]').click();
    await settle();
    await page.mouse.click(1090, 481);
    await settle();
    await page.keyboard.type('A reply');
    await settle();
    await checkpoint('replying', {doc: false});
    await page.locator('[data-wc="comment-save-button"]').click();
    await settle();
    await page.mouse.move(1200, 800);
    await rest(page);
    await checkpoint('replied');
    await page.locator('[aria-label="Resolve"]').first().click();
    await settle();
    await page.mouse.move(1200, 800);
    await rest(page);
    await checkpoint('resolved');
  }
};
