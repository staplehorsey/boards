import {drag, rest} from '../lib/ui.mjs';
// A drag selection selects the objects it touches; select all in an entered
// group selects that group's objects.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drag(page, [900, 500], [500, 380]);
    await settle();
    await rest(page);
    await checkpoint('touching', {doc: false});
    await page.keyboard.press('ControlOrMeta+g');
    await settle();
    await page.keyboard.press('Enter');
    await settle();
    await page.keyboard.press('ControlOrMeta+a');
    await settle();
    await rest(page);
    await checkpoint('all-in-group');
  }
};
