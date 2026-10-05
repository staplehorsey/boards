import {rest} from '../lib/ui.mjs';
// The Link tool: placing it asks for an address and adds a link object.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.click(1200, 800);
    await page.keyboard.press('k');
    await settle();
    await rest(page);
    await checkpoint('tool', {doc: false});
    await page.keyboard.type('Untit');
    await settle();
    await rest(page);
    await checkpoint('search', {doc: false});
    await page.keyboard.press('ControlOrMeta+a');
    await page.keyboard.type('https://example.com/page');
    await settle();
    await checkpoint('typed', {doc: false});
    await page.keyboard.press('Enter');
    await settle();
    await rest(page);
    await checkpoint('added');
  }
};
