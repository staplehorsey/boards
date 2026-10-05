import {drawWith, rest} from '../lib/ui.mjs';
// Copy link to object (defmod-alt-shift-c) puts the link on the clipboard and
// says so in a snackbar.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [500, 400], [600, 470]);
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('ControlOrMeta+a');
    await settle();
    await page.keyboard.press('ControlOrMeta+Alt+Shift+c');
    await settle();
    await page.waitForTimeout(300);
    await checkpoint('copied', {doc: false});
  }
};
