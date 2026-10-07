import {strict as assert} from 'node:assert';
// A shape that isn't a rect takes the objects that lie within its outline, not those
// that only lie within its rect: a triangle across the slanted edge of a parallelogram
// is not its child, one wholly inside is. (A pasted trapezoid inside a parallelogram
// was given a parent here that the original does not give it.) Original: eligible-parent?
// (nEc): the child's outline, a little smaller, and the line between the centers must
// not cross the parent's outline.
const objects = page => page.evaluate(() => {
  const c = $CLJS.cljs.core, flow = $CLJS.uni.flow, kw = n => c.keyword(n);
  const db = c.deref(flow.app_db), id = flow.sub(db, c.keyword('items.state.select', 'item-id'));
  const items = c.vals(c.get_in(db, c.vector(kw('items'), id, kw('woc'), kw('items'))));
  return c.clj__GT_js(c.mapv(o => c.hash_map(kw('id'), c.str(c.get(o, kw('item-id'))),
                                              kw('type'), c.name(c.get_in(o, c.vector(kw('data'), kw('shape-type')))),
                                              kw('parent'), c.some_QMARK_(c.get_in(o, c.vector(kw('data'), kw('parent-object-id')))) ? c.str(c.get_in(o, c.vector(kw('data'), kw('parent-object-id')))) : null,
                                              kw('rect'), c.get_in(o, c.vector(kw('data'), kw('rect')))),
                             c.filter(o => c._EQ_(c.get(o, kw('item-type')), kw('object')) && !c.get(o, kw('deleted')), items)));
});
const draw = async (page, settle, key, [x1, y1], [x2, y2]) => {
  await page.mouse.move(x1, y1);
  await page.keyboard.press(key);
  await settle();
  await page.mouse.move(x1, y1);
  await page.mouse.down();
  await page.mouse.move(x2, y2, {steps: 8});
  await page.mouse.up();
  await settle();
  await page.keyboard.press('Escape');
  await settle();
};

export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await draw(page, settle, 'p', [300, 300], [700, 500]);
    const [parallelogram] = await objects(page);
    assert.equal(parallelogram.type, 'parallelogram');
    const {x, y, height} = parallelogram.rect;
    // Its left edge runs from (x + 71, y + 3) to (x + 1, y + height - 3).
    await draw(page, settle, 'g', [x + 10, y + 50], [x + 80, y + 150]);
    await draw(page, settle, 'g', [x + 150, y + 50], [x + 230, y + 150]);
    await page.waitForTimeout(500);
    const all = await objects(page);
    assert.equal(all.length, 3);
    const across = all.find(o => o.type === 'triangle' && o.rect.x < x + 100);
    const within = all.find(o => o.type === 'triangle' && o.rect.x >= x + 100);
    assert.ok(across && within, 'both triangles are there');
    assert.equal(across.parent, null, 'the triangle across the edge is not its child');
    assert.equal(within.parent, parallelogram.id, 'the one within is');
    await checkpoint('shapes', {doc: false});
  }
};
