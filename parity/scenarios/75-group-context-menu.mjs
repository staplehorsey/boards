import {drag, place, rest} from '../lib/ui.mjs';
// A right click on a grouped sticky selects its group, whose menu ungroups it.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await place(page, settle, 'Sticky note', 500, 400, 'One');
    await place(page, settle, 'Sticky note', 800, 450, 'Two');
    await page.mouse.click(300, 250);
    await settle();
    await drag(page, [420, 330], [1100, 760], 16);
    await settle();
    await page.keyboard.press('Control+g');
    await settle();
    await page.mouse.click(300, 250);
    await settle();
    await page.mouse.click(620, 520, {button: 'right'});
    await settle();
    await rest(page);
    await checkpoint('group-menu', {doc: false});
    await page.locator('[role="menuitem"]', {hasText: 'Ungroup'}).first().click();
    await settle();
    await page.mouse.move(300, 850);
    await rest(page);
    await checkpoint('ungrouped');
  }
};
