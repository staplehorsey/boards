import {drawWith, rest} from '../lib/ui.mjs';
// Connector ends pressed or released near an object's edge attach there
// (rels off the center), and the elbow leaves from that side.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [500, 400], [600, 470]);
    await drawWith(page, settle, 'Diagram shapes', [850, 400], [950, 470]);
    await drawWith(page, settle, 'Diagram shapes', [850, 600], [950, 670]);
    await drawWith(page, settle, 'Connector', [550, 435], [858, 412]);
    await drawWith(page, settle, 'Connector', [520, 410], [870, 600]);
    await drawWith(page, settle, 'Connector', [590, 440], [940, 655]);
    await drawWith(page, settle, 'Connector', [550, 435], [700, 600]);
    await page.mouse.move(300, 850);
    await rest(page);
    await checkpoint('connected');
  }
};
