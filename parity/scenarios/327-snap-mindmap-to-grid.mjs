import {tool, rest} from '../lib/ui.mjs';
// Mind map nodes stay where they are when "Snap to grid" is applied (they
// don't take the grid's snap?).
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await tool(page, 'Mind map');
    await page.mouse.click(503, 497);
    await settle();
    await page.keyboard.type('Snap');
    await page.keyboard.press('Escape');
    await settle();
    for (let i = 0; i < 3; i++) {
      await page.keyboard.press('Control+ArrowRight');
      await settle();
      await page.keyboard.press('Control+ArrowDown');
      await settle();
    }
    await page.waitForTimeout(600);
    await page.mouse.click(520, 510, {button: 'right'});
    await settle();
    await page.locator('[role="menuitem"]', {hasText: 'Snap to grid'}).first().click();
    await settle();
    await page.mouse.move(300, 850);
    await rest(page);
    await checkpoint('snapped');
  }
};
