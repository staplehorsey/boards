import {rest} from '../lib/ui.mjs';
// The i key opens the image picker (a headless browser shows no chooser, so
// the events it sets off are what is compared).
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(700, 450);
    await page.keyboard.press('i');
    await settle();
    await rest(page);
    await checkpoint('picker', {doc: false});
  }
};
