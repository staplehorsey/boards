import {tool, rest} from '../lib/ui.mjs';
// alt-enter on a selected mind map node puts a new node between it and its
// parent; on the root, the new node becomes the root.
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
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Alt+Enter');
    await settle();
    await page.keyboard.type('Middle');
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('middle');
    await page.keyboard.press('Shift+Tab');
    await settle();
    await page.keyboard.press('Alt+Enter');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('new-root');
  }
};
