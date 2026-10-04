import {rest} from '../lib/ui.mjs';
// Plain text pasted from outside becomes a text object in the middle of the
// view, a paragraph per line.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.evaluate(() => navigator.clipboard.writeText('Hello world\nSecond line'));
    await page.mouse.click(700, 500);
    await settle();
    await page.keyboard.press('ControlOrMeta+v');
    await settle();
    await page.mouse.move(300, 850);
    await rest(page);
    await checkpoint('pasted');
  }
};
