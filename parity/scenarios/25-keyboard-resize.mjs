import {drawWith, rest} from '../lib/ui.mjs';
// defmod-shift-arrows resize the selection by a grid step: right/left grow and
// shrink the width (keeping the left edge), down/up the height.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [600, 400], [720, 480]);
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(660, 420);
    await settle();
    await page.keyboard.press('ControlOrMeta+Shift+ArrowRight');
    await settle();
    await page.keyboard.press('ControlOrMeta+Shift+ArrowRight');
    await settle();
    await page.keyboard.press('ControlOrMeta+Shift+ArrowDown');
    await settle();
    await rest(page);
    await checkpoint('grown');
    await page.keyboard.press('ControlOrMeta+Shift+ArrowUp');
    await settle();
    await page.keyboard.press('ControlOrMeta+Shift+ArrowLeft');
    await settle();
    await rest(page);
    await checkpoint('shrunk');
  }
};
