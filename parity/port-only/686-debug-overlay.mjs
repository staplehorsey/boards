import {strict as assert} from 'node:assert';
// The debug overlay draws what a developer asks it to: highlighted things (a
// rect, a point) and the drawings other code registers, in board coordinates
// over the canvas. Original: Iah (board.debug.views.overlay).
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(800, 400);
    await settle();
    const count = () => page.evaluate(() => document.querySelectorAll('[data-wc="canvas-overlay"] svg rect[fill="rgba(255,0,0,0.1)"], [data-wc="canvas-overlay"] svg circle[fill="rgba(255,0,0,0.1)"]').length);
    assert.equal(await count(), 0, 'nothing is drawn by default');
    await page.evaluate(() => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow, kw = (n, ns) => c.keyword(ns || null, n);
      const rect = c.hash_map(kw('x'), 300, kw('y'), 300, kw('width'), 200, kw('height'), 100);
      const pos = c.hash_map(kw('x'), 700, kw('y'), 400);
      flow.dispatch_sync(kw('set-highlighted-things', 'board.debug.state'),
        c.vector(c.vector(kw('rect'), rect), c.vector(kw('pos'), pos)));
      $CLJS.board.debug.state.add_element_BANG_('mine', () => c.vector(kw('line'),
        c.hash_map(kw('x1'), 0, kw('y1'), 0, kw('x2'), 400, kw('y2'), 400, kw('stroke'), 'red', kw('data-debug'), 'mine')));
    });
    await settle();
    assert.equal(await count(), 2, 'the rect and the point are drawn');
    assert.equal(await page.locator('[data-debug="mine"]').count(), 1, 'the registered drawing is drawn');
    await checkpoint('debug', {doc: false});
    await page.evaluate(() => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow, kw = (n, ns) => c.keyword(ns || null, n);
      flow.dispatch_sync(kw('set-highlighted-things', 'board.debug.state'), null);
      $CLJS.board.debug.state.remove_element_BANG_('mine');
    });
    await settle();
    assert.equal(await count(), 0, 'cleared');
  }
};
