import {place, rest} from '../lib/ui.mjs';
// Escape closes an open context menu and leaves the selection as it was.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await place(page, settle, 'Sticky note', 700, 500, 'Esc');
    await page.mouse.click(820, 620, {button: 'right'});
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(400, 750);
    await rest(page);
    await checkpoint('closed');
  }
};
