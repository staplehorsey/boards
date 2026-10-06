import {rest} from '../lib/ui.mjs';
// In wireframe mode, e opens the components picker; searching narrows it, and
// choosing a component closes it.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(700, 500);
    await page.keyboard.press('w');
    await settle();
    await page.keyboard.press('e');
    await settle();
    await rest(page);
    await checkpoint('picker', {doc: false});
    await page.keyboard.type('text');
    await settle();
    await checkpoint('search', {doc: false});
    await page.mouse.click(40, 84);
    await settle();
    await rest(page);
    await checkpoint('closed', {doc: false});
  }
};
