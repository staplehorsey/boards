import {drawWith, rest} from '../lib/ui.mjs';
// alt-right on a shape in a section adds the copy past the section's edge;
// the section grows to take it.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [500, 400], [620, 470]);
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await drawWith(page, settle, 'Section', [460, 340], [700, 520]);
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(560, 435);
    await settle();
    await page.keyboard.press('Alt+ArrowRight');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('grown');
  }
};
