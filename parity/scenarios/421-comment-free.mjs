import {rest} from '../lib/ui.mjs';
// Add comment's shortcut (ctrl-alt-m) puts a comment where the pointer is, on
// no object.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.waitForTimeout(1500);
    await page.mouse.click(1200, 800);
    await page.mouse.move(400, 300);
    await page.keyboard.press('Control+Alt+m');
    await settle();
    await rest(page);
    await checkpoint('box', {doc: false});
    await page.keyboard.type('Free comment');
    await settle();
    await page.locator('[data-wc="comment-save-button"]').click();
    await settle();
    await page.mouse.move(900, 700);
    await rest(page);
    await checkpoint('sent');
    await page.mouse.click(400, 300);
    await settle();
    await page.mouse.move(900, 700);
    await rest(page);
    await checkpoint('closed', {doc: false});
  }
};
