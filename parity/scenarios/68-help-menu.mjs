import {rest} from '../lib/ui.mjs';
// The action bar's help button opens the help menu.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.locator('[aria-description="Help & feedback"]').first().click();
    await settle();
    await rest(page);
    await checkpoint('open', {doc: false});
  }
};
