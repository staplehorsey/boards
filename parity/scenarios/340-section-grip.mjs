import {drawWith, rest} from '../lib/ui.mjs';
// A section without a name shows a grip of dots in place of its label while
// the pointer is near it (dAh, Lmf).
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Section', [500, 300], [900, 600]);
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(1200, 850);
    await settle();
    await page.waitForTimeout(300);
    await page.mouse.move(700, 450, {steps: 4});
    await settle();
    await rest(page);
    await checkpoint('hovered', {doc: false});
    await page.mouse.move(1200, 850, {steps: 4});
    await settle();
    await rest(page);
    await checkpoint('away', {doc: false});
  }
};
