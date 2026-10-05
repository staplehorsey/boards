import {rest} from '../lib/ui.mjs';
// The zoom menu's switches: after turning snap to grid, then cursors, off,
// the reopened menu shows them off.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    const openMenu = async () => {
      await page.getByRole('button', {name: 'Zoom', exact: true}).click();
      await settle();
      await rest(page);
    };
    await openMenu();
    await page.getByText('Snap to grid', {exact: true}).first().click();
    await settle();
    await rest(page);
    if (!(await page.getByText('Snap to grid', {exact: true}).count())) await openMenu();
    await checkpoint('grid-off', {doc: false});
    await page.getByText('Show cursors').first().click();
    await settle();
    await rest(page);
    if (!(await page.getByText('Show cursors').count())) await openMenu();
    await checkpoint('cursors-off');
  }
};
