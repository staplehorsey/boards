import {strict as assert} from 'node:assert';
import {tool} from '../lib/ui.mjs';
// The debug chunk highlighting outlines, in red over the board, the chunks
// the AI search reads the board in: the text of objects lying together; with
// a small slider value, objects far apart are separate chunks.
// Original: board.debug.state.search and the debug overlay's Fah.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    for (const [x, y, text] of [[500, 300, 'left note'], [1000, 600, 'right note']]) {
      await tool(page, 'Sticky note');
      await page.mouse.click(x, y);
      await settle();
      await page.keyboard.type(text);
      await page.keyboard.press('Escape');
      await page.keyboard.press('Escape');
      await settle();
    }
    const rects = () => page.evaluate(() => document.querySelectorAll('[data-wc="canvas-overlay"] svg rect[stroke="red"]').length);
    assert.equal(await rects(), 0, 'off by default');
    const set = (name, ...args) => page.evaluate(([n, a]) => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow;
      c.apply(flow.dispatch_sync, c.list(c.keyword('board.debug.state.search', n), ...a));
    }, [name, args]);
    await set('set-chunk-highlighting-active', true);
    await settle();
    assert.equal(await rects(), 1, 'the board fits one chunk');
    await set('set-slider-value', 10);
    await settle();
    assert.equal(await rects(), 2, 'a small limit splits the two notes');
    await checkpoint('chunks', {doc: false});
    await set('set-chunk-highlighting-active', false);
    await settle();
    assert.equal(await rects(), 0);
  }
};
