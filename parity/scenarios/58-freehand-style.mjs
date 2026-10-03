import {drag, rest} from '../lib/ui.mjs';
// A selected freehand stroke's bar changes its kind (thick marker) and color.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.keyboard.press('h');
    await settle();
    await drag(page, [500, 500], [800, 650], 24);
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(650, 575);
    await settle();
    await page.waitForTimeout(400);
    await page.locator('[data-wc="contextbar"] [aria-description="Thick marker"]').first().click();
    await settle();
    await rest(page);
    await checkpoint('thick');
    await page.locator('[data-wc="contextbar"] [aria-label="color"]').first().click();
    await settle();
    await page.locator('[data-wc="contextbar"] [aria-label="Red"]').first().click();
    await settle();
    await rest(page);
    await checkpoint('red');
  }
};
