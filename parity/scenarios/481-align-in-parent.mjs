import {drawWith, rest} from '../lib/ui.mjs';
// Aligning a single object inside a section moves it against the section's
// edge (alt-A: left, alt-W: top).
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Section', [400, 300], [900, 650]);
    await drawWith(page, settle, 'Diagram shapes', [550, 400], [650, 470]);
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(600, 435);
    await settle();
    await checkpoint('selected', {doc: false});
    await page.keyboard.press('Alt+a');
    await settle();
    await page.keyboard.press('Alt+w');
    await settle();
    await page.mouse.click(300, 800);
    await settle();
    await rest(page);
    await checkpoint('aligned');
  }
};
