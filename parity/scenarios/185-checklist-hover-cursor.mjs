import {place, rest} from '../lib/ui.mjs';
// The pointer over a checklist item's box (a hitbox of the sticky) shows the
// pointer cursor; over the item's text, the select cursor again.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await place(page, settle, 'Sticky note', 600, 450, 'First');
    await page.locator('[aria-description="More block types"]').first().click();
    await settle();
    await page.getByText('Checklist', {exact: true}).first().click();
    await settle();
    await page.keyboard.press('Escape');
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(1100, 800);
    await settle();
    // Over the checkbox of the first block (board 626,430 22x22).
    await page.mouse.move(630, 480, {steps: 4});
    await page.mouse.move(637, 441 + 51, {steps: 4});
    await settle();
    await rest(page);
    await checkpoint('over-box');
    await page.mouse.move(700, 441 + 51, {steps: 4});
    await settle();
    await rest(page);
    await checkpoint('over-text');
  }
};
