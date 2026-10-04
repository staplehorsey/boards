import {rest} from '../lib/ui.mjs';
// The zoom percentage opens the zoom menu; a fixed level zooms there.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.getByText('100%', {exact: true}).first().click();
    await settle();
    await rest(page);
    await checkpoint('menu', {doc: false});
    await page.getByText('200%', {exact: true}).first().click();
    await settle();
    await rest(page);
    await checkpoint('zoomed');
  }
};
