import {rest} from '../lib/ui.mjs';
// Number keys zoom: 5 to 50%, 1 to the content, 2 to the selection, 0 back
// to 100%.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.click(1200, 800);
    await settle();
    await page.keyboard.press('5');
    await settle();
    await rest(page);
    await checkpoint('fifty', {doc: false});
    await page.keyboard.press('1');
    await settle();
    await rest(page);
    await checkpoint('content', {doc: false});
    await page.keyboard.press('0');
    await settle();
    await rest(page);
    await checkpoint('reset');
  }
};
