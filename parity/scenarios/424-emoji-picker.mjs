import {rest} from '../lib/ui.mjs';
// The emoji picker: search, a category tab, a skin tone, and Enter picking
// the first result.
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
    await page.locator('[aria-label="Add emoji reaction"]').first().click();
    await settle();
    await page.waitForTimeout(500);
    await page.keyboard.type('heart');
    await settle();
    await page.waitForTimeout(500);
    await checkpoint('search', {doc: false});
    await page.keyboard.press('Control+a');
    await page.keyboard.press('Backspace');
    await settle();
    await page.mouse.click(677, 350);
    await settle();
    await page.waitForTimeout(500);
    await checkpoint('tab', {doc: false});
    await page.mouse.click(811, 625);
    await settle();
    await page.waitForTimeout(300);
    await checkpoint('skin', {doc: false});
    await page.mouse.click(700, 388);
    await page.keyboard.type('smile');
    await page.waitForTimeout(500);
    await page.keyboard.press('Enter');
    await settle();
    await page.mouse.move(700, 700);
    await rest(page);
    await checkpoint('picked');
  }
};
