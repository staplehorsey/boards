import {rest} from '../lib/ui.mjs';
// A reaction on a comment: the smiley opens the emoji picker and the emoji
// chosen shows under the comment.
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
    await page.mouse.move(600, 330);
    await rest(page);
    await checkpoint('thread', {doc: false});
    await page.locator('[aria-label="Add emoji reaction"]').first().click();
    await settle();
    await rest(page);
    await checkpoint('picker', {doc: false});
    await page.mouse.click(607, 460);
    await settle();
    await page.mouse.move(700, 700);
    await rest(page);
    await checkpoint('reacted');
  }
};
