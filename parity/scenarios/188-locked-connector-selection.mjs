import {drawWith, rest} from '../lib/ui.mjs';
// Locking a selected connector takes away its anchor handles (qoh); a drag
// on its line neither moves it nor starts a selection rect.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Connector', [500, 435], [800, 435]);
    await page.waitForTimeout(400);
    await page.mouse.click(650, 432);
    await settle();
    await rest(page);
    await checkpoint('selected', {doc: false});
    await page.keyboard.press('Shift+L');
    await settle();
    await rest(page);
    await checkpoint('locked');
    await page.mouse.move(650, 432);
    await page.mouse.down();
    await page.mouse.move(700, 500, {steps: 6});
    await page.mouse.up();
    await settle();
    await rest(page);
    await checkpoint('dragged-locked');
  }
};
