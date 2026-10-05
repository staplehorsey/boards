import {drawWith, drag, rest} from '../lib/ui.mjs';
// A shape sticking out of a section joins it once resized to fit inside.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Section', [500, 300], [1000, 650]);
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await drawWith(page, settle, 'Diagram shapes', [850, 500], [1100, 600]);
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(900, 540);
    await settle();
    await rest(page);
    await checkpoint('outside');
    // Its bottom right corner (board 1104,552) to inside the section.
    await drag(page, [1104, 603], [960, 603]);
    await settle();
    await rest(page);
    await checkpoint('resized-inside');
  }
};
