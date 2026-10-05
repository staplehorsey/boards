import {rest} from '../lib/ui.mjs';
// l places a line (a divider) 240px long from where it is clicked.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(800, 400);
    await page.keyboard.press('l');
    await settle();
    await page.mouse.click(800, 400);
    await settle();
    await rest(page);
    await checkpoint('placed');
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('done');
  }
};
