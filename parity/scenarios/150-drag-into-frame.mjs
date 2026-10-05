import {drawWith, drag, rest} from '../lib/ui.mjs';
// A sticky dragged with the pointer over a section joins it even where it
// sticks out; dragged off with the pointer, it leaves.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Section', [500, 300], [1000, 650]);
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(100, 400);
    await page.keyboard.press('n');
    await settle();
    await page.mouse.move(100, 402);
    await settle();
    await page.mouse.click(100, 402);
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    // Grab the sticky near its top left and drop with the pointer just inside
    // the section's left edge.
    await drag(page, [120, 420], [540, 560], 16);
    await settle();
    await rest(page);
    await checkpoint('joined');
    await drag(page, [560, 580], [300, 580], 16);
    await settle();
    await rest(page);
    await checkpoint('left');
  }
};
