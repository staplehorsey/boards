import {drag, place, rest} from '../lib/ui.mjs';
// Two selected sticky notes wrapped in a section from the context menu; the
// new section's title is edited straight away.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await place(page, settle, 'Sticky note', 500, 400, 'One');
    await place(page, settle, 'Sticky note', 800, 450, 'Two');
    await page.mouse.click(300, 250);
    await settle();
    await drag(page, [420, 330], [1100, 760], 16);
    await settle();
    await page.mouse.click(640, 520, {button: 'right'});
    await settle();
    await page.locator('[role="menuitem"]', {hasText: 'Wrap in section'}).first().click();
    await settle();
    await page.keyboard.type('Area');
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(300, 850);
    await rest(page);
    await checkpoint('wrapped');
  }
};
