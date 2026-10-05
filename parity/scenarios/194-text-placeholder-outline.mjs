import {rest} from '../lib/ui.mjs';
// Dragging out a text box shows its placeholder with a selection outline,
// as tables' do (placeholder-selection-outline*, CMg).
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(600, 400);
    await page.keyboard.press('t');
    await settle();
    await page.mouse.down();
    await page.mouse.move(700, 430, {steps: 6});
    await page.mouse.move(800, 460, {steps: 6});
    await settle();
    await rest(page);
    await checkpoint('dragging', {doc: false});
    await page.mouse.up();
    await settle();
    await page.keyboard.press('Escape');
    await settle();
  }
};
