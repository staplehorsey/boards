import {drawWith, rest} from '../lib/ui.mjs';
// Snap to grid also snaps a selected connector: its free end to the grid,
// its attached end within its object.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [500, 400], [600, 470]);
    await drawWith(page, settle, 'Connector', [583, 437], [803, 563]);
    await page.keyboard.press('ControlOrMeta+a');
    await settle();
    for (let i = 0; i < 3; i++) {
      await page.keyboard.press('Control+ArrowRight');
      await settle();
      await page.keyboard.press('Control+ArrowDown');
      await settle();
    }
    await page.waitForTimeout(600);
    await page.mouse.click(560, 440, {button: 'right'});
    await settle();
    await page.locator('[role="menuitem"]', {hasText: 'Snap to grid'}).first().click();
    await settle();
    await page.mouse.move(300, 850);
    await rest(page);
    await checkpoint('snapped');
  }
};
