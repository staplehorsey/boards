import {strict as assert} from 'node:assert';
// The Cross of the shape picker is a wireframe cross: both diagonals of its
// rect. It is placed with a click, drawn as one path, and picked by the
// pointer near either diagonal only.
// Original: the :w-cross renderer and hit test (c2c).
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.evaluate(() => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow;
      flow.dispatch_sync(c.keyword('board.flowchart.tools.state', 'select-shape-tool'), c.keyword('cross'));
    });
    await settle();
    await page.mouse.move(700, 300);
    await page.waitForTimeout(300);
    await page.mouse.click(700, 300);
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    const objects = await page.evaluate(() => window.__parity.objects());
    const cross = objects.find(o => o.type === 'w-cross');
    assert.ok(cross, 'a cross was added: ' + JSON.stringify(objects.map(o => o.type)));
    assert.equal(cross.rect.width, 192);
    assert.equal(cross.rect.height, 96);
    // Hit test, in board points: on a diagonal and in a corner it doesn't reach.
    const hits = await page.evaluate(({x, y, width, height}) => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow, kw = n => c.keyword(n);
      const db = c.deref(flow.app_db);
      const board = flow.sub(db, c.keyword('items.state.select', 'item-id'));
      const o = c.first(c.filter(o => c._EQ_(c.get_in(o, c.vector(kw('data'), kw('object-type'))), kw('w-cross')),
                                 c.vals(c.get_in(db, c.vector(kw('items'), board, kw('woc'), kw('items'))))));
      const hit = (px, py) => $CLJS.board.hover.state.hit_object_QMARK_.call(null, null, o, c.hash_map(kw("x"), px, kw("y"), py));
      return {
        center: !!hit(x + width / 2, y + height / 2),
        diagonal: !!hit(x + width / 4, y + height / 4),
        otherDiagonal: !!hit(x + width * 3 / 4, y + height / 4),
        farCorner: !!hit(x + width - 4, y + 4 + 40),
        outside: !!hit(x - 50, y - 50),
        path: !!c.get_in(o, c.vector(kw('data'), kw('path')))
      };
    }, cross.rect);
    assert.ok(hits.path, 'the cross has a path');
    assert.ok(hits.center && hits.diagonal && hits.otherDiagonal, JSON.stringify(hits));
    assert.ok(!hits.outside, JSON.stringify(hits));
    assert.ok(!hits.farCorner, 'a point away from both diagonals is not a hit: ' + JSON.stringify(hits));
    await checkpoint('cross', {doc: false});
  }
};
