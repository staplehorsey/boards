import {rest} from '../lib/ui.mjs';
// The titlebar registers the "Rename" and "Board info" commands: searching the
// command menu finds them, and running "Rename" puts the title into editing.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(700, 700);
    await page.keyboard.press('ControlOrMeta+k');
    await settle();
    await page.keyboard.type('rename');
    await settle();
    await rest(page);
    await checkpoint('rename', {doc: false});
    await page.keyboard.press('Enter');
    await settle();
    await rest(page);
    await checkpoint('renaming', {doc: false});
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('ControlOrMeta+k');
    await settle();
    await page.keyboard.type('info');
    await settle();
    await rest(page);
    await checkpoint('info', {doc: false});
  }
};
