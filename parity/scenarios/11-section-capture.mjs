import {drawWith, rest} from '../lib/ui.mjs';
// A section drawn around shapes and their connector adopts all of them.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [600, 400], [700, 470]);
    await drawWith(page, settle, 'Diagram shapes', [900, 400], [1000, 470]);
    await drawWith(page, settle, 'Connector', [650, 435], [950, 435]);
    await drawWith(page, settle, 'Section', [560, 330], [1060, 520]);
    await rest(page);
    await checkpoint('captured');
  }
};
