import {drag, rest} from '../lib/ui.mjs';
// Clicking an object in a group selects the group; dragging it moves the
// whole group.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.click(1200, 800);
    await page.keyboard.press('ControlOrMeta+a');
    await settle();
    await page.keyboard.press('ControlOrMeta+g');
    await settle();
    await page.mouse.click(1200, 800);
    await settle();
    await page.mouse.click(440, 400);
    await settle();
    await rest(page);
    await checkpoint('clicked', {doc: false});
    await drag(page, [440, 400], [540, 460]);
    await settle();
    await rest(page);
    await checkpoint('moved');
  }
};
