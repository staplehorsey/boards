import {strict as assert} from 'node:assert';
// Enter in a note's title adds another note below it (shift-Enter to its
// right) and opens that for its title; an empty note takes no Enter.
// Original: board.plan.note.state/plugin ("enter").
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.evaluate(() => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow, kw = (n, ns) => c.keyword(ns, n);
      const id = flow.sub(c.deref(flow.app_db), kw('item-id', 'items.state.select'));
      c.apply(flow.dispatch_sync, c.list(kw('update-item', 'items.state.ops'), id,
        item => c.assoc_in(item, c.vector(kw('data'), kw('template?')), true)));
    });
    await settle();
    const notes = () => page.evaluate(() => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow, kw = (n, ns) => c.keyword(ns, n);
      const db = c.deref(flow.app_db);
      const id = flow.sub(db, kw('item-id', 'items.state.select'));
      const obj = $CLJS.board.plan.note.object;
      const items = c.vals(c.get_in(db, c.vector(kw('items'), id, kw('woc'), kw('items'))));
      return c.into_array(c.map(o => JSON.stringify({
        title: obj.title_of(o), rect: c.clj__GT_js(c.get_in(o, c.vector(kw('data'), kw('rect'))))}),
        c.filter(o => c._EQ_(c.get_in(o, c.vector(kw('data'), kw('object-type'))), kw('note')) && !c.get(o, kw('deleted')), items)));
    }).then(list => list.map(JSON.parse));
    await page.keyboard.press('Shift+C');
    await settle();
    await page.mouse.dblclick(900, 700);
    await settle();
    await page.keyboard.type('First');
    await page.keyboard.press('Enter');
    await settle();
    let list = await notes();
    assert.equal(list.length, 2, 'Enter adds a note');
    const first = list.find(n => n.title === 'First');
    const second = list.find(n => n.title !== 'First');
    assert.ok(first && second, JSON.stringify(list));
    assert.equal(second.rect.x, first.rect.x, 'below the first');
    assert.ok(second.rect.y > first.rect.y + first.rect.height, 'under it');
    await page.keyboard.type('Second');
    await page.keyboard.press('Shift+Enter');
    await settle();
    list = await notes();
    assert.equal(list.length, 3, 'shift-Enter adds a note');
    const third = list.find(n => n.title !== 'First' && n.title !== 'Second');
    assert.ok(third.rect.x > second.rect.x + second.rect.width, 'at the right of the second');
    assert.equal(third.rect.y, second.rect.y, 'level with the second');
    // The new, empty note takes no Enter.
    await page.keyboard.press('Enter');
    await settle();
    assert.equal((await notes()).length, 3, 'an empty note adds nothing');
    await checkpoint('three-notes', {doc: false});
    await page.keyboard.press('Escape');
    await settle();
  }
};
