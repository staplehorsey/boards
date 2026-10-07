import {strict as assert} from 'node:assert';
// A selected actor of a sequence diagram shows a quick-add pill at its
// lifeline while the pointer is on it: a click on its right half adds a
// connector to the nearest actor on that side, at that height, opened for its
// text; a press that moves draws one instead, to where it is let go.
// Original: board.sequence-diagram.state (N7e, P7e, T7e, U7e, V7e, X7e) and
// the pill views (mHh, iHh, eHh).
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

    // Three actors in a row.
    for (const [x, name] of [[700, 'Alice'], [950, 'Bob'], [1200, 'Carol']]) {
      await dispatch('board.flowchart.tools.state', 'select-shape-tool', ':sd-actor');
      await settle();
      await page.mouse.click(x, 150);
      await settle();
      await page.keyboard.type(name);
      await page.keyboard.press('Escape');
      await settle();
    }
    const actors = (await of('sd-actor')).sort((a, b) => a.rect.x - b.rect.x);
    assert.equal(actors.length, 3);
    const [alice, bob, carol] = actors;
    const cx = a => a.rect.x + a.rect.width / 2;
    const y = alice.rect.y + 200 + 48;   // (the board sits 48px under the top)
    await page.keyboard.press('Escape');
    await settle();

    // Select Bob and put the pointer on his lifeline: the pill appears there.
    await page.mouse.click(cx(bob), bob.rect.y + 48 + 10);
    await settle();
    await page.mouse.move(cx(bob), y - 20, {steps: 4});
    await page.mouse.move(cx(bob) + 1, y, {steps: 4});
    await page.waitForTimeout(400);
    assert.ok(await page.locator('[data-wc="sd-quickadd-pill"]').count(), 'the pill is at the lifeline');
    await checkpoint('pill', {doc: false});

    // A click on its right half adds a connector to Carol, at that height.
    await page.mouse.click(cx(bob) + 12, y);
    await settle();
    let connectors = await of('connector');
    assert.equal(connectors.length, 1, 'a connector');
    assert.equal(connectors[0].fromId, bob.id);
    assert.equal(connectors[0].toId, carol.id);
    assert.ok(Math.abs(connectors[0].fromRel.dy - (y - 48 - bob.rect.y)) <= 12, 'at the height of the pill: ' + connectors[0].fromRel.dy);
    assert.equal(connectors[0].toRel.dy, connectors[0].fromRel.dy, 'at the same height at Carol');
    await page.keyboard.type('hello');
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(1300, 900);
    await page.waitForTimeout(400);
    await checkpoint('connector-added', {doc: false});

    // A click on the left half of Bob's pill adds one to Alice, in the style of the first.
    await page.mouse.click(cx(bob), bob.rect.y + 48 + 10);
    await settle();
    await page.mouse.move(cx(bob), y + 60, {steps: 4});
    await page.mouse.move(cx(bob) + 1, y + 70, {steps: 4});
    await page.waitForTimeout(400);
    await page.mouse.click(cx(bob) - 12, y + 70);
    await settle();
    connectors = await of('connector');
    assert.equal(connectors.length, 2, 'a second connector');
    const second = connectors.find(c => c.toId === alice.id);
    assert.ok(second, 'to Alice: ' + JSON.stringify(connectors.map(c => [c.fromId === bob.id, c.toId === alice.id])));
    assert.equal(second.color, connectors.find(c => c.toId === carol.id).color, 'in the same style');
    await page.keyboard.press('Escape');
    await settle();

    // A press that moves draws a connector to where it is let go: free, on no actor.
    await page.mouse.click(cx(alice), alice.rect.y + 48 + 10);
    await settle();
    await page.mouse.move(cx(alice), y + 120, {steps: 4});
    await page.mouse.move(cx(alice) + 1, y + 130, {steps: 4});
    await page.waitForTimeout(400);
    await page.mouse.move(cx(alice) + 12, y + 130, {steps: 2});
    await page.mouse.down();
    await page.mouse.move(cx(alice) + 60, y + 150, {steps: 5});
    await page.mouse.move(cx(alice) + 100, y + 190, {steps: 5});
    await page.waitForTimeout(300);
    await checkpoint('drawing', {doc: false});
    await page.mouse.up();
    await settle();
    connectors = await of('connector');
    assert.equal(connectors.length, 3, 'a third connector');
    const drawn = connectors.find(c => c.fromId === alice.id);
    assert.ok(drawn && (drawn.toId === 'undefined' || drawn.toId === 'null' || drawn.toId === ''), 'it ends on no actor: ' + JSON.stringify(drawn));
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Escape');
    await settle();

    // Undo takes the last one back.
    await page.keyboard.press('Control+z');
    await settle();
    assert.equal((await of('connector')).length, 2, 'undone');
  }
};
