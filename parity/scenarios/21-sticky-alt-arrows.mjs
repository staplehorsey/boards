import {place, rest} from '../lib/ui.mjs';
// alt-arrows on a selected sticky add a sticky beside it (skipping past
// stickies in the way) and start editing it.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await place(page, settle, 'Sticky note', 700, 500, 'First');
    await page.keyboard.press('Alt+ArrowRight');
    await settle();
    await page.keyboard.type('Right');
    await page.keyboard.press('Escape');
    await settle();
    // Left of the new sticky is the first one, so this one goes past it.
    await page.keyboard.press('Alt+ArrowLeft');
    await settle();
    await page.keyboard.type('Skipped');
    await checkpoint('editing', {doc: false});
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('done');
  }
};
