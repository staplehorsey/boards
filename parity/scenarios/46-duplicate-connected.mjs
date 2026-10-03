import {drawWith, rest} from '../lib/ui.mjs';
// Duplicating two connected shapes copies the connector between them too.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [600, 400], [700, 470]);
    await drawWith(page, settle, 'Diagram shapes', [900, 400], [1000, 470]);
    await drawWith(page, settle, 'Connector', [650, 435], [950, 435]);
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(1200, 800);
    await page.keyboard.press('ControlOrMeta+a');
    await settle();
    await page.keyboard.press('ControlOrMeta+d');
    await settle();
    await rest(page);
    await checkpoint('duplicated');
  }
};
