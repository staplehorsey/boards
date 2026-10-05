import {rest} from '../lib/ui.mjs';
// Markdown pasted onto the board becomes a text object with its marks,
// links, list and checklist items.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.evaluate(() => navigator.clipboard.writeText('Some **bold** and [docs](https://d.com)\n- one\n- [x] done\nplain'));
    await page.mouse.click(700, 500);
    await settle();
    await page.keyboard.press('ControlOrMeta+v');
    await settle();
    await page.mouse.move(300, 850);
    await rest(page);
    await checkpoint('pasted');
  }
};
