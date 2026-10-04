import {rest} from '../lib/ui.mjs';
// A right click on the empty board opens its context menu; Zoom in zooms
// around the clicked point and closes it.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.click(900, 500, {button: 'right'});
    await settle();
    await rest(page);
    await checkpoint('open', {doc: false});
    await page.locator('[role="menuitem"]', {hasText: 'Zoom in'}).first().click();
    await settle();
    await page.mouse.move(700, 700);
    await rest(page);
    await checkpoint('zoomed', {doc: false});
  }
};
