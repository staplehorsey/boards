import {drawWith, rest} from '../lib/ui.mjs';
// A connector drawn from a shape in a section to empty space in the section
// goes in the section (the object around it).
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Section', [400, 300], [900, 650]);
    await drawWith(page, settle, 'Diagram shapes', [450, 400], [550, 470]);
    await page.mouse.click(300, 800);
    await settle();
    await drawWith(page, settle, 'Connector', [550, 435], [800, 500]);
    await page.mouse.click(300, 800);
    await settle();
    await rest(page);
    await checkpoint('drawn');
  }
};
