import {drawWith, rest} from '../lib/ui.mjs';
// A connector is hit near its line, not anywhere in its bounding box: a
// click in the box away from the line selects nothing, one on the line
// selects the connector (Y0d).
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Connector', [500, 300], [800, 600]);
    await page.mouse.click(1100, 800);
    await settle();
    await page.mouse.click(760, 340);
    await settle();
    await rest(page);
    await checkpoint('off-line', {doc: false});
    await page.mouse.click(1100, 800);
    await settle();
    await page.mouse.click(656, 450);
    await settle();
    await rest(page);
    await checkpoint('on-line', {doc: false});
  }
};
