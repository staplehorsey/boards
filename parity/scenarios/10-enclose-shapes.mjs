import {drawWith} from '../lib/ui.mjs';
// A shape drawn around existing shapes adopts them (they become its children
// and draw above it).
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [700, 400], [800, 470]);
    await drawWith(page, settle, 'Diagram shapes', [900, 400], [1000, 470]);
    await drawWith(page, settle, 'Diagram shapes', [620, 330], [1080, 560]);
    await checkpoint('enclosed');
  }
};
