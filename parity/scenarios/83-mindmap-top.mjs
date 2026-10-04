import {tool, rest} from '../lib/ui.mjs';
// A vertical map's root grows a branch upwards from its top add-child button.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await tool(page, 'Mind map');
    await page.mouse.click(500, 450);
    await settle();
    await page.keyboard.type('Root');
    await page.keyboard.press('Tab');
    await settle();
    await page.keyboard.type('Down');
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(530, 495);
    await settle();
    await page.waitForTimeout(400);
    await page.locator('[data-wc="contextbar"] [aria-description="Vertical"]').first().click();
    await settle();
    await page.mouse.move(550, 442);
    await settle();
    await page.mouse.click(550, 442);
    await settle();
    await page.keyboard.type('Up');
    await page.keyboard.press('Tab');
    await settle();
    await page.keyboard.type('Leaf');
    await page.keyboard.press('Enter');
    await settle();
    await page.keyboard.type('Leaf 2');
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(300, 850);
    await rest(page);
    await checkpoint('top');
  }
};
