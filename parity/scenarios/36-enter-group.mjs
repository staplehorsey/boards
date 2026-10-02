import {rest} from '../lib/ui.mjs';
// Enter on a selected group enters it: clicking then selects the object
// inside; Escape leaves the group.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.click(1200, 800);
    await page.keyboard.press('ControlOrMeta+a');
    await settle();
    await page.keyboard.press('ControlOrMeta+g');
    await settle();
    await page.keyboard.press('Enter');
    await settle();
    await rest(page);
    await checkpoint('entered', {doc: false});
    await page.mouse.click(780, 300);
    await settle();
    await rest(page);
    await checkpoint('inner-selected', {doc: false});
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('left');
  }
};
