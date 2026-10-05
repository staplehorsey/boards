import {rest} from '../lib/ui.mjs';
// The icon tool's picker: x opens it with the search focused, typing fills
// the search, the decoration buttons switch between multicolor, fill and
// outline, and escape closes it.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(700, 500);
    await page.keyboard.press('x');
    await settle();
    await rest(page);
    await checkpoint('open', {doc: false});
    await page.keyboard.type('star');
    await settle();
    await checkpoint('search', {doc: false});
    await page.locator('button[aria-description="Fill"]').click();
    await settle();
    await checkpoint('fill', {doc: false});
    await page.locator('button[aria-description="Outline"]').click();
    await settle();
    await page.mouse.move(700, 500);
    await rest(page);
    await checkpoint('outline', {doc: false});
    await page.locator('[role="menu"] input').press('Escape');
    await settle();
    await rest(page);
    await checkpoint('closed', {doc: false});
  }
};
