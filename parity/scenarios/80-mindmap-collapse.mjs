import {tool, rest} from '../lib/ui.mjs';
// Collapsing a mind map node from its bar hides its subtree; expanding brings
// it back.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await tool(page, 'Mind map');
    await page.mouse.click(500, 450);
    await settle();
    await page.keyboard.type('Root');
    await page.keyboard.press('Tab');
    await settle();
    await page.keyboard.type('Child');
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
    await page.mouse.click(725, 492);
    await settle();
    await page.waitForTimeout(400);
    await page.locator('[data-wc="contextbar"] [aria-description="Collapse"]').first().click();
    await settle();
    await page.mouse.move(300, 850);
    await rest(page);
    await checkpoint('collapsed');
    // An arrow doesn't go into a collapsed node.
    await page.keyboard.press('ArrowRight');
    await settle();
    await page.keyboard.press('Control+/');
    await settle();
    await rest(page);
    await checkpoint('expanded');
  }
};
