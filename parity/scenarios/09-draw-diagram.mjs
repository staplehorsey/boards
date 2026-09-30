import {drawWith, rest} from '../lib/ui.mjs';
// Draw two shapes (they snap to the grid) and connect them with a connector.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [600, 400], [700, 470]);
    await drawWith(page, settle, 'Diagram shapes', [900, 400], [1000, 470]);
    await rest(page);
    await checkpoint('shapes');
    await drawWith(page, settle, 'Connector', [650, 435], [950, 435]);
    await rest(page);
    await checkpoint('connected');
  }
};
