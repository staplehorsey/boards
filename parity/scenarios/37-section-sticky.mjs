import {drawWith, rest} from '../lib/ui.mjs';
// A sticky placed with the n tool on a section lands on it (without joining it).
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Section', [500, 300], [1000, 650]);
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(700, 450);
    await page.keyboard.press('n');
    await settle();
    await page.mouse.move(700, 452);
    await settle();
    await page.mouse.click(700, 452);
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('sticky-on-section');
  }
};
