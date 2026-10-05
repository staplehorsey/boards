import {drawWith, rest} from '../lib/ui.mjs';
// The context bar's menus: More (…) opens the object menu above or below
// the bar; with two shapes and a sticky note selected, the filter button's
// menu groups them by type, shape and color, and a row selects that group.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [600, 400], [760, 480]);
    await drawWith(page, settle, 'Diagram shapes', [800, 400], [900, 480]);
    await page.mouse.click(1000, 800);
    await settle();
    await page.mouse.click(680, 440);
    await settle();
    await rest(page);
    await page.locator('[aria-label="overflow"] button').last().click();
    await settle();
    await rest(page);
    await checkpoint('more', {doc: false});
    await page.mouse.click(1000, 800);
    await settle();
    await page.keyboard.press('n');
    await page.mouse.click(1000, 450);
    await settle();
    await page.mouse.click(1200, 800);
    await settle();
    await page.mouse.move(550, 300);
    await page.mouse.down();
    await page.mouse.move(1150, 560, {steps: 10});
    await page.mouse.up();
    await settle();
    await rest(page);
    await page.locator('[aria-label="overflow"] button').first().click();
    await settle();
    await rest(page);
    await checkpoint('filter', {doc: false});
    await page.getByText('Rectangle', {exact: true}).click();
    await settle();
    await rest(page);
    await checkpoint('filtered', {doc: false});
  }
};
