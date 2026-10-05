import {rest} from '../lib/ui.mjs';
// The command menu: defmod-k opens it, typing searches the commands, enter on
// an empty search browses the categories, a category lists its commands, and
// running "Zoom to 50%" closes the menu, zooms, and remembers it as recent.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(700, 700);
    await page.keyboard.press('ControlOrMeta+k');
    await settle();
    await rest(page);
    await checkpoint('open', {doc: false});
    await page.keyboard.type('zoom');
    await settle();
    await rest(page);
    await checkpoint('search', {doc: false});
    await page.keyboard.press('ArrowDown');
    await page.keyboard.press('ArrowDown');
    await settle();
    await checkpoint('arrows', {doc: false});
    await page.keyboard.press('ControlOrMeta+a');
    await page.keyboard.press('Backspace');
    await settle();
    await page.keyboard.press('Enter');
    await settle();
    await rest(page);
    await checkpoint('browse', {doc: false});
    await page.locator('[data-wc="command-menu"] [data-nav="view"]').click();
    await settle();
    await rest(page);
    await checkpoint('view', {doc: false});
    await page.locator('[data-wc="command-menu"] [data-nav="board-zoom-50"]').click();
    await settle();
    await rest(page);
    await checkpoint('zoomed');
    await page.keyboard.press('ControlOrMeta+k');
    await settle();
    await rest(page);
    await checkpoint('recent', {doc: false});
    await page.keyboard.press('Escape');
    await settle();
    await checkpoint('closed', {doc: false});
  }
};
