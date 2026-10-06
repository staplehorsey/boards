import {rest} from '../lib/ui.mjs';
// The star on a card page (favorites need the server: nothing changes).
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
    await page.keyboard.type('Favourite me');
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(1200, 800);
    await rest(page);
    await page.locator('[aria-description="Expand card"]').first().click();
    await settle();
    await page.waitForTimeout(1500);
    await page.locator('[aria-description="Add to favorites"]').first().click();
    await settle();
    await page.mouse.move(700, 500);
    await rest(page);
    await checkpoint('starred', {doc: false});
  }
};
