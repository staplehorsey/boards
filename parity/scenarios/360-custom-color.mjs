import {rest} from '../lib/ui.mjs';
// The color palette's add button makes a custom color and opens its editor;
// typing a hex code sets it, Save keeps it, and the palette then lists it
// after the others.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await settle();
    await page.waitForTimeout(1000);
    await page.mouse.move(440, 470);
    await page.waitForTimeout(300);
    await page.mouse.click(440, 470);
    await settle();
    await page.waitForTimeout(400);
    await page.locator('[data-wc="contextbar"] [aria-label="color"]').first().click();
    await settle();
    await page.locator('[data-wc="contextbar"] button:has(svg)').filter({has: page.locator('[aria-hidden]')}).last().waitFor({state: 'attached'}).catch(() => {});
    await page.locator('[aria-description="Add custom color"], [aria-label="Add custom color"]').first().click();
    await settle();
    const hex = page.locator('[data-wc="contextbar"] input[data-fancy-input]').first();
    await hex.fill('#e5337a');
    await settle();
    await page.mouse.move(700, 900);
    await rest(page);
    await checkpoint('editor', {doc: false});
    await page.getByRole('button', {name: 'Save', exact: true}).click();
    await settle();
    await page.mouse.move(700, 900);
    await rest(page);
    await checkpoint('saved', {doc: false});
    await page.locator('[data-wc="contextbar"] [aria-label="color"]').first().click();
    await settle();
    await page.mouse.move(700, 900);
    await rest(page);
    await checkpoint('palette', {doc: false});
  }
};
