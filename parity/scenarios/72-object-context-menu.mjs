import {place, rest} from '../lib/ui.mjs';
// A right click on a sticky note selects it and opens the object menu; the
// Arrange submenu opens on hover; Lock locks the note.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await place(page, settle, 'Sticky note', 700, 500, 'First');
    await page.mouse.click(400, 300);
    await settle();
    await page.mouse.click(820, 620, {button: 'right'});
    await settle();
    await rest(page);
    await checkpoint('open', {doc: false});
    await page.locator('[role="menuitem"]', {hasText: 'Arrange'}).first().hover();
    await page.waitForTimeout(400);
    await rest(page);
    await checkpoint('arrange', {doc: false});
    await page.locator('[role="menuitem"]', {hasText: 'Lock'}).first().click();
    await settle();
    await page.mouse.move(400, 750);
    await rest(page);
    await checkpoint('locked');
  }
};
