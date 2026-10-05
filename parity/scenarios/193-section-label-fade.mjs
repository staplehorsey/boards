import {drawWith, rest} from '../lib/ui.mjs';
// A section's name is highlighted while the pointer is over the empty
// section (JXh), and fades out as the board is zoomed far out, past 8 (CXh).
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Section', [500, 300], [900, 600]);
    await page.keyboard.press('Escape');
    await settle();
    await page.waitForTimeout(300);
    await page.mouse.click(510, 292);
    await settle();
    await page.keyboard.press('Enter');
    await settle();
    await page.keyboard.type('Plan');
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(1200, 850);
    await settle();
    // Over an empty section its name is highlighted.
    await page.mouse.move(700, 450, {steps: 4});
    await settle();
    await rest(page);
    await checkpoint('hovered', {doc: false});
    // Ctrl+wheel zooms out by a quarter per step, to about 9.3.
    await page.keyboard.down('Control');
    for (let i = 0; i < 10; i++) {
      await page.mouse.wheel(0, 250);
      await settle();
    }
    await page.keyboard.up('Control');
    await rest(page);
    await checkpoint('fading', {doc: false});
    await page.keyboard.down('Control');
    await page.mouse.wheel(0, 1000);
    await page.keyboard.up('Control');
    await settle();
    await rest(page);
    await checkpoint('faded', {doc: false});
  }
};
