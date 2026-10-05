import {rest} from '../lib/ui.mjs';
// In wireframe mode, x opens the wireframe icon picker (no decoration
// choice), and its close button leaves the tool.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(700, 500);
    await page.keyboard.press('w');
    await settle();
    await rest(page);
    await checkpoint('wireframe', {doc: false});
    await page.keyboard.press('x');
    await settle();
    await rest(page);
    await checkpoint('picker', {doc: false});
    await page.keyboard.type('home');
    await settle();
    await checkpoint('search', {doc: false});
    await page.mouse.click(40, 84);
    await settle();
    await rest(page);
    await checkpoint('closed', {doc: false});
  }
};
