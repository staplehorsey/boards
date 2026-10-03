import {drawWith, rest} from '../lib/ui.mjs';
// Resizing a connected shape re-routes its connector.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [600, 400], [700, 470]);
    await drawWith(page, settle, 'Diagram shapes', [900, 500], [1000, 570]);
    await drawWith(page, settle, 'Connector', [650, 435], [950, 535]);
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(620, 420);
    await settle();
    for (let i = 0; i < 3; i++) { await page.keyboard.press('ControlOrMeta+Shift+ArrowDown'); await settle(); }
    await page.keyboard.press('ControlOrMeta+Shift+ArrowRight');
    await settle();
    await rest(page);
    await checkpoint('resized');
  }
};
