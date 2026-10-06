import {strict as assert} from 'node:assert';
// Enter in a card's title adds another card below it (shift-Enter to its
// right); an empty card takes no Enter.
// Original: board.plan.task.state/plugin ("enter").
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    const cards = () => page.evaluate(() => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow, kw = (n, ns) => c.keyword(ns, n);
      const db = c.deref(flow.app_db);
      const id = flow.sub(db, kw('item-id', 'items.state.select'));
      const items = c.vals(c.get_in(db, c.vector(kw('items'), id, kw('woc'), kw('items'))));
      return c.into_array(c.map(o => JSON.stringify(c.clj__GT_js(c.get_in(o, c.vector(kw('data'), kw('rect'))))),
        c.filter(o => c._EQ_(c.get_in(o, c.vector(kw('data'), kw('object-type'))), kw('task')) && !c.get(o, kw('deleted')), items)));
    }).then(list => list.map(JSON.parse));
    await page.keyboard.press('Shift+C');
    await settle();
    await page.mouse.dblclick(900, 700);
    await settle();
    await page.keyboard.type('First');
    await page.keyboard.press('Enter');
    await settle();
    let list = await cards();
    assert.equal(list.length, 2, 'Enter adds a card');
    list.sort((a, b) => a.y - b.y);
    assert.equal(list[1].x, list[0].x, 'below the first');
    assert.ok(list[1].y > list[0].y + list[0].height - 1, 'under it');
    await page.keyboard.type('Second');
    await page.keyboard.press('Shift+Enter');
    await settle();
    list = await cards();
    assert.equal(list.length, 3, 'shift-Enter adds a card');
    await page.keyboard.press('Enter');
    await settle();
    assert.equal((await cards()).length, 3, 'an empty card adds nothing');
    await checkpoint('three-cards', {doc: false});
    await page.keyboard.press('Escape');
    await settle();
  }
};
