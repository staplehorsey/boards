import {rest} from '../lib/ui.mjs';
// A stack's plus button adds a card to it, which takes a title; the stack
// lays its cards out in a column.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.locator('[aria-description="Card mode"]').first().click();
    await settle();
    await page.mouse.click(1200, 800);
    await page.keyboard.press('s');
    await settle();
    await page.mouse.click(500, 300);
    await settle();
    await page.keyboard.type('To do');
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(534, 330);
    await settle();
    await page.mouse.click(534, 330);
    await settle();
    await page.keyboard.type('First');
    await settle();
    await checkpoint('typing', {doc: false});
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(534, 330);
    await settle();
    await page.mouse.click(534, 330);
    await settle();
    await page.keyboard.type('Second');
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(1200, 800);
    await rest(page);
    await checkpoint('cards');
  }
};
