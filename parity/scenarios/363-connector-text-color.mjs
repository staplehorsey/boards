import {drag, drawWith, rest} from '../lib/ui.mjs';
// While a connector's label is edited the context bar offers a text color.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [500, 400], [600, 470]);
    await drawWith(page, settle, 'Diagram shapes', [850, 400], [950, 470]);
    await page.mouse.move(700, 300);
    await page.keyboard.press('c');
    await settle();
    await drag(page, [550, 435], [900, 435]);
    await page.waitForTimeout(600);
    await page.keyboard.type('Hello');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(300, 850);
    await rest(page);
    await page.mouse.click(620, 435);
    await settle();
    await page.waitForTimeout(400);
    await page.locator('[data-wc="contextbar"] [aria-description="Text options"], [data-wc="contextbar"] [aria-description="Edit text"]').first().click();
    await settle();
    await rest(page);
    await checkpoint('text-options', {doc: false});
    await page.locator('[data-wc="contextbar"] [aria-label="color"]').first().click();
    await settle();
    await page.locator('[data-wc="contextbar"] [aria-label="Red"]').first().click();
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(300, 850);
    await rest(page);
    await checkpoint('colored');
  }
};
