import {rest} from '../lib/ui.mjs';
// Shift-/ opens the keyboard shortcuts modal only when the experimental
// feature is on, which it is not by default: nothing opens.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(700, 450);
    await page.keyboard.press('Shift+/');
    await settle();
    await rest(page);
    await checkpoint('pressed', {doc: false});
  }
};
