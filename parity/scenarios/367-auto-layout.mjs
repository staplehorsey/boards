import {drawWith, rest} from '../lib/ui.mjs';
// Shift+Alt+V lays the selected shapes and their connectors out in layers
// top to bottom (ELK layered); Shift+Alt+H lays them out left to right.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [500, 400], [600, 470]);
    await drawWith(page, settle, 'Diagram shapes', [900, 600], [1000, 670]);
    await drawWith(page, settle, 'Diagram shapes', [450, 750], [550, 820]);
    await drawWith(page, settle, 'Connector', [550, 435], [950, 635]);
    await drawWith(page, settle, 'Connector', [550, 435], [500, 785]);
    await page.keyboard.press('Escape');
    await page.keyboard.press('ControlOrMeta+a');
    await settle();
    await page.keyboard.press('Shift+Alt+KeyV');
    await settle();
    await rest(page);
    await checkpoint('top-to-bottom');
    await page.keyboard.press('Shift+Alt+KeyH');
    await settle();
    await rest(page);
    await checkpoint('left-to-right');
  }
};
