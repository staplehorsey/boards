import {tool, rest} from '../lib/ui.mjs';
// A branch's color, picked from the context bar, reaches the nodes under it.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await tool(page, 'Mind map');
    await page.mouse.click(500, 450);
    await settle();
    await page.keyboard.type('Root');
    await page.keyboard.press('Tab');
    await settle();
    await page.keyboard.type('Branch');
    await page.keyboard.press('Tab');
    await settle();
    await page.keyboard.type('Leaf');
    await page.keyboard.press('Shift+Tab');
    await settle();
    await page.waitForTimeout(400);
    await page.locator('[data-wc="contextbar"] [aria-label="color"]').first().click();
    await settle();
    await page.locator('[data-wc="contextbar"] [aria-label="Green"]').first().click();
    await settle();
    await rest(page);
    await checkpoint('colored');
  }
};
