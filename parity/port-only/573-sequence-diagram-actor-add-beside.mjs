import {strict as assert} from 'node:assert';
// A selected actor of a sequence diagram shows add buttons on its free sides:
// a click adds an actor beside it (96px away, of its style and size, with no
// text), selected and opened for its name; a side with something beside it
// has no button.
// Original: board.sequence-diagram.state (bHh, K7e, J7e, WGh).
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    page.on('console', m => { if (m.type() === 'error') console.log('console:', m.text().slice(0, 400)); });
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    const dispatch = (ns, name, ...args) => page.evaluate(([ns, name, args]) => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow;
      c.apply(flow.dispatch_sync, c.list(c.keyword(ns, name), ...args.map(a => (typeof a === 'string' && a[0] === ':') ? c.keyword(a.slice(1)) : a)));
    }, [ns, name, args]);
    const objects = () => page.evaluate(() => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow, kw = (n, ns) => c.keyword(ns, n);
      const db = c.deref(flow.app_db);
      const id = flow.sub(db, kw('item-id', 'items.state.select'));
      const get = (o, ...ks) => c.get_in(o, c.vector(kw('data'), ...ks.map(k => c.keyword(k))));
      const type = o => { const t = get(o, 'object-type'); return t ? c.name(t) : ''; };
      return c.into_array(c.map(o => JSON.stringify({
        type: type(o), id: c.str(c.get(o, kw('item-id'))),
        rect: c.clj__GT_js(get(o, 'rect')), stem: get(o, 'stem-height'),
        fromId: c.str(get(o, 'from-id')), toId: c.str(get(o, 'to-id')),
        fromRel: c.clj__GT_js(get(o, 'from-rel')), toRel: c.clj__GT_js(get(o, 'to-rel')),
        color: c.clj__GT_js(get(o, 'style', 'color'))}),
        c.filter(o => ['sd-actor', 'connector'].includes(type(o)) && !c.get(o, kw('deleted')),
          c.vals(c.get_in(db, c.vector(kw('items'), id, kw('woc'), kw('items'))))))).map(JSON.parse);
    });
    const of = async type => (await objects()).filter(o => o.type === type);

    await dispatch('board.flowchart.tools.state', 'select-shape-tool', ':sd-actor');
    await settle();
    await page.mouse.click(800, 200);
    await settle();
    await page.keyboard.type('Alice');
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    const first = (await of('sd-actor'))[0];
    await page.mouse.click(first.rect.x + first.rect.width / 2, first.rect.y + 48 + 10);
    await settle();
    await page.mouse.move(first.rect.x + first.rect.width / 2, first.rect.y + 48 + 10);
    await page.waitForTimeout(400);
    assert.equal(await page.locator('[data-wc="sd-actor-add-left"]').count(), 1, 'a button on the left');
    assert.equal(await page.locator('[data-wc="sd-actor-add-right"]').count(), 1, 'a button on the right');
    await page.locator('[data-wc="sd-actor-add-right"]').hover();
    await page.waitForTimeout(300);
    await checkpoint('hover', {doc: false});
    await page.locator('[data-wc="sd-actor-add-right"]').click();
    await settle();
    await page.keyboard.type('Bob');
    await page.keyboard.press('Escape');
    await settle();
    const actors = (await of('sd-actor')).sort((a, b) => a.rect.x - b.rect.x);
    assert.equal(actors.length, 2, 'a second actor');
    assert.equal(actors[1].rect.x, actors[0].rect.x + actors[0].rect.width + 96, 'beside it');
    assert.equal(actors[1].rect.y, actors[0].rect.y);
    assert.equal(actors[1].rect.width, actors[0].rect.width);
    await page.mouse.move(100, 600);
    await page.waitForTimeout(300);
    await checkpoint('added', {doc: false});
    // The first has Bob on its right now: no button there.
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(actors[0].rect.x + actors[0].rect.width / 2, actors[0].rect.y + 48 + 10);
    await settle();
    assert.equal(await page.locator('[data-wc="sd-actor-add-left"]').count(), 1, 'the left is still free');
    // (Undo takes back the name, then the actor.)
    for (let i = 0; i < 3 && (await of('sd-actor')).length > 1; i++) {
      await page.keyboard.press('Control+z');
      await settle();
    }
    assert.equal((await of('sd-actor')).length, 1, 'undone');
  }
};
