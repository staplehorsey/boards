import {tool, rest} from '../lib/ui.mjs';
// Five branches off a root: their lines fan out over the root's middle half.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await tool(page, 'Mind map');
    await page.mouse.click(400, 400);
    await settle();
    await page.keyboard.type('Root');
    await page.keyboard.press('Tab');
    await settle();
    await page.keyboard.type('A');
    for (const k of ['B', 'Ccc', 'D', 'E']) {
      await page.keyboard.press('ControlOrMeta+Enter');
      await settle();
      await page.keyboard.type(k);
    }
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('branches');
  }
};
