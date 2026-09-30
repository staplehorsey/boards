import {drawWith, rest} from '../lib/ui.mjs';
// Arrow keys nudge the selected shape (its connector follows); alt-] and
// alt-[ change its z-order.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [600, 400], [700, 470]);
    await drawWith(page, settle, 'Diagram shapes', [900, 400], [1000, 470]);
    await drawWith(page, settle, 'Connector', [650, 435], [950, 435]);
    await page.mouse.click(650, 420);
    await settle();
    await page.keyboard.press('ArrowRight');
    await page.keyboard.press('Shift+ArrowDown');
    await settle();
    await rest(page);
    await checkpoint('nudged');
    await page.keyboard.press('Alt+BracketRight');
    await settle();
    await rest(page);
    await checkpoint('to-front');
    await page.keyboard.press('Alt+BracketLeft');
    await settle();
    await rest(page);
    await checkpoint('to-back');
  }
};
