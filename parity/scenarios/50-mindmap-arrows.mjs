import {tool, rest} from '../lib/ui.mjs';
// Arrow keys move the selection between mind map nodes.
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
    await page.keyboard.press('ArrowLeft');
    await settle();
    await rest(page);
    await checkpoint('parent');
    await page.keyboard.press('ArrowRight');
    await settle();
    await rest(page);
    await checkpoint('child');
  }
};
