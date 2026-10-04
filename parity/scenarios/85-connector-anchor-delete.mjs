import {drawWith, rest} from '../lib/ui.mjs';
// Delete with a connector's end handle selected removes the connector (one
// without waypoints).
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [500, 400], [600, 470]);
    await drawWith(page, settle, 'Diagram shapes', [850, 400], [950, 470]);
    await drawWith(page, settle, 'Connector', [550, 435], [900, 435]);
    await page.waitForTimeout(400);
    await page.mouse.move(900, 435);
    await settle();
    await page.mouse.down();
    await page.mouse.up();
    await settle();
    await page.mouse.move(300, 850);
    await rest(page);
    await checkpoint('anchor-selected');
    await page.keyboard.press('Delete');
    await settle();
    await rest(page);
    await checkpoint('deleted');
  }
};
