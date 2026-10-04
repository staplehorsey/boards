import {drawWith, rest} from '../lib/ui.mjs';
// Copy and paste through the system clipboard: each paste lands a step
// further down and right; cut removes the selection.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [500, 400], [600, 470]);
    await drawWith(page, settle, 'Diagram shapes', [750, 400], [850, 470]);
    await drawWith(page, settle, 'Connector', [550, 435], [800, 435]);
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('ControlOrMeta+a');
    await settle();
    await page.keyboard.press('ControlOrMeta+c');
    await settle();
    await page.keyboard.press('ControlOrMeta+v');
    await settle();
    await rest(page);
    await checkpoint('pasted');
    await page.keyboard.press('ControlOrMeta+v');
    await settle();
    await rest(page);
    await checkpoint('pasted-again');
    await page.keyboard.press('ControlOrMeta+x');
    await settle();
    await rest(page);
    await checkpoint('cut');
  }
};
