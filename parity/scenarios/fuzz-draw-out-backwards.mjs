// Found by parity/fuzz.mjs: a line drawn with the line tool up or to the left came out as a flat
// 12px stub at the press (the generic placement sized it from its corner and never below its
// minimum), and a sticky or shape dragged out backwards took a 12px minimum instead of the
// original's (48 for a sticky, 4 for a shape). A line goes from the press to the pointer either way.
import {drag} from '../lib/ui.mjs';

export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    const out = async (key, from, to) => {
      await page.mouse.move(from[0], from[1]);
      await page.keyboard.press(key);
      await settle();
      await drag(page, from, to, 8);
      await settle();
      await page.keyboard.press('Escape');
      await page.keyboard.press('Escape');
      await settle();
    };
    await out('l', [700, 450], [560, 250]);
    await out('l', [800, 450], [950, 300]);
    await out('l', [800, 600], [650, 750]);
    await checkpoint('lines');
    await out('n', [1150, 400], [1050, 300]);
    await out('r', [1150, 700], [1050, 600]);
    await checkpoint('backwards');
  }
};
