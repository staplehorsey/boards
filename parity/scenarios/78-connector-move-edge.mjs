import {drag, drawWith, rest} from '../lib/ui.mjs';
// Dragging the middle segment's handle of a selected elbow connector moves
// that segment.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [500, 400], [600, 470]);
    await drawWith(page, settle, 'Diagram shapes', [680, 620], [780, 690]);
    await drawWith(page, settle, 'Connector', [550, 435], [730, 655]);
    await page.waitForTimeout(400);
    await drag(page, [640, 549], [640, 590], 12);
    await settle();
    await page.mouse.move(300, 850);
    await rest(page);
    await checkpoint('moved');
  }
};
