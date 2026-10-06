import {drawWith, drag, rest} from '../lib/ui.mjs';
// A connector between two shapes follows them: with one end in a section and the other outside it stays
// out; once both are in it the connector is in the section too.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Section', [600, 250], [1100, 650]);
    await page.keyboard.press('Escape');
    await settle();
    await drawWith(page, settle, 'Diagram shapes', [100, 450], [180, 510]);
    await drawWith(page, settle, 'Diagram shapes', [300, 450], [380, 510]);
    await drawWith(page, settle, 'Connector', [182, 480], [298, 480]);
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('drawn');
    // One end goes in.
    await drag(page, [140, 480], [700, 480], 16);
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('one-in');
    // And the other.
    await drag(page, [340, 480], [900, 480], 16);
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('both-in');
  }
};
