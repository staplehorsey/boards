import {rest} from '../lib/ui.mjs';
// The comment menu: Quote reply opens the reply box with the comment quoted,
// and sending it adds a reply with the quote.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.waitForTimeout(1500);
    await page.mouse.click(1200, 800);
    await page.mouse.move(400, 300);
    await page.keyboard.press('Control+Alt+m');
    await settle();
    await page.keyboard.type('Hello there');
    await settle();
    await page.locator('[data-wc="comment-save-button"]').click();
    await settle();
    await page.locator('[data-wc="comment-container"] button[aria-label="More"]').first().click();
    await settle();
    await rest(page);
    await checkpoint('menu', {doc: false});
    await page.locator('[role="menuitem"]', {hasText: 'Quote reply'}).click();
    await settle();
    await rest(page);
    await checkpoint('quoted', {doc: false});
    await page.locator('[data-wc="comment-save-button"]').click();
    await settle();
    await page.mouse.move(900, 700);
    await rest(page);
    await checkpoint('sent');
  }
};
