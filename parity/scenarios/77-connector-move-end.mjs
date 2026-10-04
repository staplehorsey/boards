import {drag, drawWith, rest} from '../lib/ui.mjs';
// Dragging a selected connector's end handle onto another shape re-attaches
// that end there.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [500, 400], [600, 470]);
    await drawWith(page, settle, 'Diagram shapes', [850, 400], [950, 470]);
    await drawWith(page, settle, 'Diagram shapes', [680, 620], [780, 690]);
    await drawWith(page, settle, 'Connector', [550, 435], [900, 435]);
    await page.waitForTimeout(400);
    await drag(page, [900, 435], [730, 655], 16);
    await settle();
    await page.mouse.move(300, 850);
    await rest(page);
    await checkpoint('moved');
  }
};
