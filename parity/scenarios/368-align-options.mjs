import {drawWith, rest} from '../lib/ui.mjs';
// With a connector among the selected objects only Distribute vertically
// stays (connectors take no other alignment): two shapes and a connector.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [500, 400], [600, 470]);
    await drawWith(page, settle, 'Diagram shapes', [900, 600], [1000, 670]);
    await drawWith(page, settle, 'Connector', [550, 435], [950, 635]);
    await page.keyboard.press('Escape');
    await page.keyboard.press('ControlOrMeta+a');
    await settle();
    await rest(page);
    await checkpoint('shapes-and-connector', {doc: false});
  }
};
