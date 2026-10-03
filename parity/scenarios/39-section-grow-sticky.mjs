import {drawWith, place, rest} from '../lib/ui.mjs';
// alt-right on a sticky in a section adds a sticky past the section's edge;
// the section grows to take it.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await place(page, settle, 'Sticky note', 600, 450, 'Inside');
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await drawWith(page, settle, 'Section', [560, 370], [880, 690]);
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(720, 600);
    await settle();
    await page.keyboard.press('Alt+ArrowRight');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('grown');
  }
};
