import {drawWith, rest} from '../lib/ui.mjs';
// alt-arrows on a selected shape add a copy beside it joined by a connector;
// when the spot holds a shape already joined to it, the copy steps aside.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [500, 400], [620, 470]);
    await page.keyboard.press('Alt+ArrowRight');
    await settle();
    await page.keyboard.type('Next');
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('added');
    await page.keyboard.press('Alt+ArrowLeft');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('stepped-aside');
  }
};
