import {tool, rest} from '../lib/ui.mjs';
// The root's bar switches a mind map to the vertical layout.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await tool(page, 'Mind map');
    await page.mouse.click(500, 300);
    await settle();
    await page.keyboard.type('Root');
    await page.keyboard.press('Tab');
    await settle();
    await page.keyboard.type('A');
    await page.keyboard.press('ControlOrMeta+Enter');
    await settle();
    await page.keyboard.type('B');
    await page.keyboard.press('Tab');
    await settle();
    await page.keyboard.type('C');
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Shift+Tab');
    await settle();
    await page.keyboard.press('Shift+Tab');
    await settle();
    await page.waitForTimeout(400);
    await page.locator('[data-wc="contextbar"] [aria-description="Vertical"]').first().click();
    await settle();
    await rest(page);
    await checkpoint('vertical');
  }
};
