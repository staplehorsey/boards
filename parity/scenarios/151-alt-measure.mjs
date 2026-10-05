import {rest} from '../lib/ui.mjs';
// With one object selected, holding alt over another shows the distances
// between them, and hides the selected object's handles.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.click(1200, 800);
    await settle();
    // The shape, then the pointer over the sticky with alt held.
    await page.mouse.click(792, 348);
    await settle();
    await page.mouse.move(444, 420);
    await settle();
    await page.keyboard.down('Alt');
    await settle();
    await rest(page);
    await checkpoint('measuring');
    await page.keyboard.up('Alt');
    await settle();
    await rest(page);
    await checkpoint('released');
  }
};
