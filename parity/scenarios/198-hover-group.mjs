import {drag, rest} from '../lib/ui.mjs';
// The pointer over an object in a group outlines the group (what a click
// selects); inside the entered group, the object (NMg).
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drag(page, [900, 500], [500, 380]);
    await settle();
    await page.keyboard.press('ControlOrMeta+g');
    await settle();
    await page.mouse.click(1200, 800);
    await settle();
    await page.mouse.move(800, 360, {steps: 6});
    await page.mouse.move(792, 348, {steps: 4});
    await settle();
    await rest(page);
    await checkpoint('over-member', {doc: false});
    await page.keyboard.press('Enter');
    await settle();
    await page.mouse.click(792, 348);
    await settle();
    await page.mouse.click(1200, 800);
    await settle();
    await page.mouse.move(800, 360, {steps: 6});
    await page.mouse.move(792, 348, {steps: 4});
    await settle();
    await rest(page);
    await checkpoint('inside-group', {doc: false});
  }
};
