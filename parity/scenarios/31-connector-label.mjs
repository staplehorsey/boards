import {drawWith, rest} from '../lib/ui.mjs';
// A new connector opens its label: typing labels it at the middle.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [600, 400], [700, 470]);
    await drawWith(page, settle, 'Diagram shapes', [900, 400], [1000, 470]);
    await drawWith(page, settle, 'Connector', [650, 435], [950, 435]);
    await page.keyboard.type('Yes');
    await settle();
    await checkpoint('typing', {doc: false});
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('labelled');
  }
};
