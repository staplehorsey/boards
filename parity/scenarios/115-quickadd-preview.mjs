import {drawWith, rest} from '../lib/ui.mjs';
// Hovering a selected shape's quick-add arrow previews the connector and the
// shape it would add.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.keyboard.press('q');
    await settle();
    await drawWith(page, settle, 'Diagram shapes', [500, 400], [620, 470]);
    await rest(page);
    await page.locator('[data-wc="quickadd-connector-right"]').first().hover();
    await settle();
    await page.waitForTimeout(400);
    await checkpoint('preview', {doc: false});
  }
};
