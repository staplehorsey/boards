import {rest} from '../lib/ui.mjs';
// Card mode's stack tool places a stack of cards: a column with a title.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.locator('[aria-description="Card mode"]').first().click();
    await settle();
    await page.mouse.click(1200, 800);
    await page.keyboard.press('s');
    await settle();
    await page.mouse.move(500, 300);
    await settle();
    await checkpoint('tool', {doc: false});
    await page.mouse.click(500, 300);
    await settle();
    await checkpoint('placed', {doc: false});
    await page.keyboard.type('To do');
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(1200, 800);
    await rest(page);
    await checkpoint('stack');
  }
};
