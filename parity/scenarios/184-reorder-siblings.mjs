import {place, rest} from '../lib/ui.mjs';
// Z-order: two selected stickies brought to the front (alt-]) come out in
// reverse, then go to the back (alt-[); the third is sent backward and
// brought forward from the Arrange menu, one sibling step at a time.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await place(page, settle, 'Sticky note', 300, 300, 'A');
    await place(page, settle, 'Sticky note', 600, 300, 'B');
    await place(page, settle, 'Sticky note', 900, 300, 'C');
    await page.mouse.click(1200, 800);
    await settle();
    await page.mouse.click(350, 400);
    await page.keyboard.down('Shift');
    await page.mouse.click(650, 400);
    await page.keyboard.up('Shift');
    await settle();
    await page.keyboard.press('Alt+BracketRight');
    await settle();
    await rest(page);
    await checkpoint('front');
    await page.keyboard.press('Alt+BracketLeft');
    await settle();
    await rest(page);
    await checkpoint('back');
    await page.mouse.click(1200, 800);
    await settle();
    for (const item of ['Send backward', 'Bring forward']) {
      await page.mouse.click(950, 400, {button: 'right'});
      await settle();
      await page.locator('[role="menuitem"]', {hasText: 'Arrange'}).first().hover();
      await page.waitForTimeout(400);
      await page.locator('[role="menuitem"]', {hasText: item}).first().click();
      await settle();
      await rest(page);
      await checkpoint(item === 'Send backward' ? 'backward' : 'forward');
    }
  }
};
