import {drag, rest} from '../lib/ui.mjs';
// Dragging a group's corner resizes the objects in it.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.click(1200, 800);
    await page.keyboard.press('ControlOrMeta+a');
    await settle();
    await page.keyboard.press('ControlOrMeta+g');
    await settle();
    // The group spans 324,252 – 888,612 on the board (48px lower on screen).
    await drag(page, [888, 660], [1000, 740]);
    await settle();
    await rest(page);
    await checkpoint('resized');
  }
};
