import {drawWith, drag, rest} from '../lib/ui.mjs';
// A section resized to take in a shape beside it adopts the shape; shrunk
// again, it lets the shape go.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Section', [500, 300], [1000, 650]);
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await drawWith(page, settle, 'Diagram shapes', [1100, 420], [1250, 520]);
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(700, 500);
    await settle();
    // The section's bottom right corner past the shape.
    await drag(page, [996, 648], [1320, 648]);
    await settle();
    await rest(page);
    await checkpoint('grown');
    await drag(page, [1320, 648], [1000, 648]);
    await settle();
    await rest(page);
    await checkpoint('shrunk');
  }
};
