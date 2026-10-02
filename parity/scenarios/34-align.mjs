import {rest} from '../lib/ui.mjs';
// The multi-selection bar aligns the selected objects, then distributes them.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.click(1200, 800);
    await page.keyboard.press('ControlOrMeta+a');
    await settle();
    await page.locator('[aria-description="Align top"]').click();
    await settle();
    await rest(page);
    await checkpoint('aligned');
    await page.locator('[aria-description="Distribute horizontally"]').click();
    await settle();
    await rest(page);
    await checkpoint('distributed');
  }
};
