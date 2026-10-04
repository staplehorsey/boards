import {tool, rest} from '../lib/ui.mjs';
// The root's left add-child button grows a branch on its left side.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await tool(page, 'Mind map');
    await page.mouse.click(500, 450);
    await settle();
    await page.keyboard.type('Root');
    await page.keyboard.press('Tab');
    await settle();
    await page.keyboard.type('Right');
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(530, 495);
    await settle();
    await page.waitForTimeout(400);
    await page.mouse.move(484, 495);
    await settle();
    await page.mouse.click(484, 495);
    await settle();
    await page.keyboard.type('Left');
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
    await checkpoint('left');
  }
};
