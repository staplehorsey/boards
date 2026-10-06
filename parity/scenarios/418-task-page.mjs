import {rest} from '../lib/ui.mjs';
// Expand card opens the card's page, with its discussion and fields; a
// colour chosen there is the card's colour on the board.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.locator('[aria-description="Card mode"]').first().click();
    await settle();
    await page.mouse.click(1200, 800);
    await page.keyboard.press('a');
    await settle();
    await page.mouse.click(600, 400);
    await settle();
    await page.keyboard.type('Write the plan');
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(1200, 800);
    await rest(page);
    await page.locator('[aria-description="Expand card"]').first().click();
    await settle();
    await page.waitForTimeout(1500);
    await page.mouse.move(700, 500);
    await rest(page);
    await checkpoint('page', {doc: false});
    await page.locator('[aria-label="Pink"]').first().click();
    await settle();
    await page.mouse.move(700, 500);
    await rest(page);
    await checkpoint('pink');
  }
};
