import {drawWith, rest} from '../lib/ui.mjs';
// The z-order keys of the Arrange commands: ] to the front, [ to the back,
// mod-] one step forward, mod-[ one step back.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [500, 400], [620, 470]);
    await drawWith(page, settle, 'Diagram shapes', [560, 430], [680, 500]);
    await drawWith(page, settle, 'Diagram shapes', [620, 460], [740, 530]);
    await page.mouse.click(510, 410);
    await settle();
    for (const [name, key] of [['front', ']'], ['back', '['], ['forward', 'ControlOrMeta+]'], ['backward', 'ControlOrMeta+[']]) {
      await page.keyboard.press(key);
      await settle();
      await page.mouse.move(300, 800);
      await rest(page);
      await checkpoint(name);
    }
  }
};
