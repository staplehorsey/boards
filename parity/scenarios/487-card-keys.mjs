import {rest} from '../lib/ui.mjs';
// A selected card: shift-enter adds a card to its right, which takes a title.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.locator('[aria-description="Card mode"]').first().click();
    await settle();
    await page.mouse.dblclick(400, 300);
    await settle();
    await page.keyboard.type('First');
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Shift+Enter');
    await settle();
    await page.keyboard.type('Second');
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(1200, 800);
    await rest(page);
    await checkpoint('added');
  }
};
