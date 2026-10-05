import {rest} from '../lib/ui.mjs';
// Card mode: its toolbar offers cards and stacks; a card is placed with a
// click and takes a title.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.locator('[aria-description="Card mode"]').first().click();
    await settle();
    await rest(page);
    await checkpoint('mode', {doc: false});
    await page.mouse.click(1200, 800);
    await page.keyboard.press('a');
    await settle();
    await page.mouse.click(600, 400);
    await settle();
    await page.keyboard.type('First card');
    await settle();
    await checkpoint('typed', {doc: false});
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('card');
  }
};
