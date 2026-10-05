import {drawWith, rest} from '../lib/ui.mjs';
// A connector goes in the innermost object holding both its ends: between
// two shapes in a section it joins the section, as it does from a shape in
// the section to the section itself.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [550, 400], [650, 470]);
    await drawWith(page, settle, 'Diagram shapes', [800, 400], [900, 470]);
    await drawWith(page, settle, 'Section', [500, 300], [1000, 650]);
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await drawWith(page, settle, 'Connector', [600, 435], [850, 435]);
    await drawWith(page, settle, 'Connector', [600, 450], [700, 600]);
    await page.mouse.move(300, 850);
    await rest(page);
    await checkpoint('connected');
  }
};
