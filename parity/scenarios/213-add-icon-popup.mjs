import {drawWith, rest} from '../lib/ui.mjs';
// A shape's context bar Add icon button opens the icon picker popup (empty
// without the icon index), shift+x toggles it too, and a click outside
// closes it.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [600, 400], [760, 480]);
    await page.mouse.click(1000, 800);
    await settle();
    await page.mouse.click(680, 440);
    await settle();
    await rest(page);
    await page.locator('[data-wc="add-icon-option"]').click();
    await settle();
    await rest(page);
    await checkpoint('open', {doc: false});
    await page.locator('[role="menu"] button[aria-description="Outline"]').click();
    await settle();
    await checkpoint('outline', {doc: false});
    await page.mouse.click(1000, 800);
    await settle();
    await page.mouse.click(680, 440);
    await settle();
    await rest(page);
    await checkpoint('closed', {doc: false});
    await page.keyboard.press('Shift+X');
    await settle();
    await rest(page);
    await checkpoint('shift-x', {doc: false});
  }
};
