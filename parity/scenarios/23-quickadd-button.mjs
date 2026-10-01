import {drawWith, rest} from '../lib/ui.mjs';
// In the diagram mode, the quick-add arrow beside a selected shape adds a
// connected copy on that side.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.keyboard.press('q');
    await settle();
    await drawWith(page, settle, 'Diagram shapes', [500, 400], [620, 470]);
    await rest(page);
    await page.locator('[data-wc="quickadd-connector-down"]').first().click();
    await settle();
    await page.keyboard.type('Below');
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('added');
  }
};
