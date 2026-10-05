import {place, rest} from '../lib/ui.mjs';
// The plus buttons around a selected sticky note: hovering one shows the
// note it would add (GVg), pressing it adds that note beside and edits it
// (FVg).
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await place(page, settle, 'Sticky note', 600, 400);
    await page.mouse.click(700, 500);
    await settle();
    await rest(page);
    // The right edge of the 240px note placed at 600,400 (its middle).
    await page.mouse.move(841, 516, {steps: 6});
    await settle();
    await rest(page);
    await checkpoint('hover', {doc: false});
    await page.mouse.down();
    await page.mouse.up();
    await settle();
    await page.keyboard.type('Next');
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(700, 850);
    await rest(page);
    await checkpoint('added');
  }
};
