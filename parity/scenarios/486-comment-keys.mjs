import {drawWith, rest} from '../lib/ui.mjs';
// With one object selected ctrl-alt-m comments on that object; shift-alt-c
// hides the comment badges (with a snackbar) and shows them again.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.waitForTimeout(1500);
    await drawWith(page, settle, 'Diagram shapes', [500, 400], [640, 480]);
    await page.mouse.click(1000, 800);
    await settle();
    await page.mouse.click(570, 440);
    await settle();
    await page.keyboard.press('Control+Alt+m');
    await settle();
    await rest(page);
    await checkpoint('box', {doc: false});
    await page.keyboard.type('On the shape');
    await settle();
    await page.locator('[data-wc="comment-save-button"]').click();
    await settle();
    await page.mouse.click(1000, 800);
    await settle();
    await rest(page);
    await checkpoint('commented');
    await page.keyboard.press('Shift+Alt+c');
    await settle();
    await rest(page);
    await checkpoint('hidden');
    await page.waitForTimeout(3500);
    await page.keyboard.press('Shift+Alt+c');
    await settle();
    await page.mouse.move(1100, 850);
    await rest(page);
    await checkpoint('shown', {doc: false});
  }
};
