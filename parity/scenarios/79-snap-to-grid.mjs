import {place, rest} from '../lib/ui.mjs';
// A sticky note nudged off the grid snaps back from its context menu.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await place(page, settle, 'Sticky note', 503, 497, 'Snap');
    for (let i = 0; i < 3; i++) {
      await page.keyboard.press('Control+ArrowRight');
      await settle();
      await page.keyboard.press('Control+ArrowDown');
      await settle();
    }
    await page.waitForTimeout(600);
    await page.mouse.click(620, 610, {button: 'right'});
    await settle();
    await page.locator('[role="menuitem"]', {hasText: 'Snap to grid'}).first().click();
    await settle();
    await page.mouse.move(300, 850);
    await rest(page);
    await checkpoint('snapped');
  }
};
