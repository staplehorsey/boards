import {place, rest} from '../lib/ui.mjs';
// A bold sticky saved as the default style (defmod-shift-d) makes the next
// sticky's text bold too.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await place(page, settle, 'Sticky note', 500, 400, 'Bold');
    await page.keyboard.press('ControlOrMeta+b');
    await settle();
    await page.keyboard.press('ControlOrMeta+Shift+d');
    await settle();
    await place(page, settle, 'Sticky note', 850, 450, 'Next');
    await rest(page);
    await checkpoint('placed');
  }
};
