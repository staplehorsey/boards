import {tool, rest} from '../lib/ui.mjs';
// defmod-d on a selected mind map node copies it and its subtree beside it.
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
    await page.keyboard.press('Shift+Tab');
    await settle();
    await page.keyboard.press('Control+d');
    await settle();
    await page.keyboard.type('Copy');
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('duplicated');
  }
};
