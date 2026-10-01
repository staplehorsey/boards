import {drawWith, rest} from '../lib/ui.mjs';
// Enter edits the selected shape with its text selected; typing replaces it.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [600, 400], [760, 500]);
    await page.keyboard.press('Enter');
    await settle();
    await page.keyboard.type('Start');
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Enter');
    await settle();
    await page.keyboard.type('Renamed');
    await checkpoint('editing', {doc: false});
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('done');
  }
};
