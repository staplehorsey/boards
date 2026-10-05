import {place, rest} from '../lib/ui.mjs';
// Clicking a checklist item's box (a hitbox of the sticky) checks it; a
// second click unchecks it. The sticky is deselected before the first click.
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
    // The checkbox of the first block (board 626,430 22x22).
    await page.mouse.click(637, 441 + 51);
    await settle();
    await rest(page);
    await checkpoint('checked');
    await page.mouse.click(637, 441 + 51);
    await settle();
    await rest(page);
    await checkpoint('unchecked');
  }
};
