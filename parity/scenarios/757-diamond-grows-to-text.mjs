import {rest} from '../lib/ui.mjs';
// A diamond grows to its text: five lines (120 high) in a diamond of 192 need
// a box of 120 between insets of a quarter of its height, so it grows to 240
// (its box grows with it), not just by what the first box lacked.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(600, 450);
    await page.keyboard.press('d');
    await settle();
    await page.mouse.click(600, 450);
    await settle();
    await page.keyboard.type('Is the session token valid and not expired?');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(300, 800);
    await rest(page);
    await checkpoint('typed');
  }
};
