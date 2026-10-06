import {strict as assert} from 'node:assert';
// The sequence diagram: an actor placed with the shape picker's actor tool,
// its lifeline, and a connector that locks to the lifeline.
// Original: board.sequence-diagram.state and the :sd-actor methods.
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
        fromRel: c.clj__GT_js(get(o, 'from-rel')), toRel: c.clj__GT_js(get(o, 'to-rel'))}),
        c.filter(o => ['sd-actor', 'connector', 'sequence-diagram'].includes(type(o)) && !c.get(o, kw('deleted')),
          c.vals(c.get_in(db, c.vector(kw('items'), id, kw('woc'), kw('items'))))))).map(JSON.parse);
    });
    const dispatchVk = (ns, name, ...args) => page.evaluate(([ns, name, args]) => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow;
      const vk = flow.sub(c.deref(flow.app_db), c.keyword('board.viewport.state', 'focused-pane-viewport-key'));
      c.apply(flow.dispatch_sync, c.list(c.keyword(ns, name), vk, ...args));
    }, [ns, name, args]);
    const diagramInfo = () => page.evaluate(() => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow, kw = (n, ns) => c.keyword(ns, n);
      const D = $CLJS.board.sequence_diagram.diagram;
      const db = c.deref(flow.app_db);
      const id = flow.sub(db, kw('item-id', 'items.state.select'));
      const type = o => { const t = c.get_in(o, c.vector(kw('data'), kw('object-type'))); return t ? c.name(t) : ''; };
      return c.into_array(c.map(o => JSON.stringify({
        id: c.str(c.get(o, kw('item-id'))),
        rect: c.clj__GT_js(c.get_in(o, c.vector(kw('data'), kw('rect')))),
        participants: c.into_array(c.map(p => D.text_of(c.get(p, kw('content'))), D.participants(o))),
        events: c.into_array(c.map(e => JSON.stringify({text: D.text_of(c.get(e, kw('content'))), dashed: c.get_in(e, c.vector(kw('style'), kw('deco'))) === kw('dashes', null) ? true : false,
                                                      from: D.participant_index(o, c.get(e, kw('from'))), to: D.participant_index(o, c.get(e, kw('to')))}), D.events(o)))}),
        c.filter(o => type(o) === 'sequence-diagram' && !c.get(o, kw('deleted')),
          c.vals(c.get_in(db, c.vector(kw('items'), id, kw('woc'), kw('items'))))))).map(x => { const d = JSON.parse(x); d.events = d.events.map(JSON.parse); return d; });
    });
    const of = async type => (await objects()).filter(o => o.type === type);

    // The actor tool places an actor, opened for its name.
    await dispatch('board.flowchart.tools.state', 'select-shape-tool', ':sd-actor');
    await settle();
    await page.mouse.click(900, 150);
    await settle();
    await page.keyboard.type('Alice');
    await page.keyboard.press('Escape');
    await settle();
    let actors = await of('sd-actor');
    assert.equal(actors.length, 1, 'an actor');
    assert.equal(actors[0].rect.width, 192);
    assert.equal(actors[0].stem, 384);
    assert.ok(actors[0].rect.height >= 24 && actors[0].rect.height < 80, 'as tall as its name: ' + actors[0].rect.height);

    await dispatch('board.flowchart.tools.state', 'select-shape-tool', ':sd-actor');
    await settle();
    await page.mouse.click(1200, 150);
    await settle();
    await page.keyboard.type('Bob');
    await page.keyboard.press('Escape');
    await settle();
    actors = await of('sd-actor');
    assert.equal(actors.length, 2, 'two actors');
    await page.mouse.move(1300, 900);
    await page.waitForTimeout(400);
    await checkpoint('actors', {doc: false});

    // A connector drawn between the lifelines locks to them, at the height it was drawn at.
    await page.keyboard.press('Escape');
    await dispatch('board.connector.state', 'select-connector-tool');
    await settle();
    const [alice, bob] = [...actors].sort((a, b) => a.rect.x - b.rect.x);
    const y = alice.rect.y + 160;
    const ax = alice.rect.x + alice.rect.width / 2, bx = bob.rect.x + bob.rect.width / 2;
    await page.mouse.move(ax + 4, y + 48, {steps: 3});
    await page.mouse.down();
    await page.mouse.move(bx - 40, y + 48, {steps: 8});
    await page.mouse.move(bx + 3, y + 48, {steps: 4});
    await page.mouse.up();
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    const connectors = await of('connector');
    assert.equal(connectors.length, 1, 'a connector');
    const [c] = connectors;
    assert.equal(c.fromId, alice.id);
    assert.equal(c.toId, bob.id);
    assert.equal(c.fromRel.locked_QMARK_ ?? c.fromRel['locked?'], true, 'locked to the lifeline: ' + JSON.stringify(c.fromRel));
    assert.equal(c.fromRel.rx, 0.5);
    assert.ok(Math.abs(c.fromRel.dy - 160) <= 12, 'its height: ' + c.fromRel.dy);
    assert.ok(Math.abs(c.toRel.dy - 160) <= 12, 'at the same height: ' + c.toRel.dy);
    // Deselected, the lifelines show where the connector meets them.
    await page.mouse.click(700, 700);
    await settle();
    await page.mouse.move(1300, 900);
    await page.waitForTimeout(400);
    await checkpoint('connector-locked', {doc: false});

    // Actors and the connector between them combine into one diagram.
    await page.mouse.move(895, 110);
    await page.mouse.down();
    await page.mouse.move(1200, 400, {steps: 6});
    await page.mouse.move(1430, 580, {steps: 6});
    await page.mouse.up();
    await settle();
    await dispatchVk('board.sequence-diagram.compound.combine', 'combine-selected-as-sd');
    await settle();
    assert.equal((await of('sd-actor')).length, 0, 'the actors are gone');
    assert.equal((await of('connector')).length, 0, 'and the connector');
    let diagrams = await diagramInfo();
    assert.equal(diagrams.length, 1, 'a diagram');
    assert.deepEqual(diagrams[0].participants, ['Alice', 'Bob']);
    assert.equal(diagrams[0].events.length, 1, 'its event');
    assert.ok(Math.abs(diagrams[0].rect.x - 900) <= 2, 'where the first actor was: ' + diagrams[0].rect.x);
    await page.mouse.click(700, 700);
    await settle();
    await page.mouse.move(1300, 900);
    await page.waitForTimeout(400);
    await checkpoint('combined', {doc: false});

    // Split puts the actors and the connector back.
    await page.mouse.click(1000, 156 + 20);
    await settle();
    await dispatchVk('board.sequence-diagram.compound.combine', 'split-selected');
    await settle();
    assert.equal((await of('sequence-diagram')).length, 0);
    assert.equal((await of('sd-actor')).length, 2, 'the actors are back');
    assert.equal((await of('connector')).length, 1, 'and the connector');
    const back = (await of('connector'))[0];
    assert.equal(back.fromRel['locked?'], true, 'locked to the lifeline again');
    await dispatchVk('board.selection.state', 'unselect-objects');
    await settle();
    await checkpoint('split', {doc: false});

    // Undo the split, then the combine.
    await page.keyboard.press('Control+z');
    await settle();
    assert.equal((await of('sequence-diagram')).length, 1, 'undoing the split brings the diagram back');
    assert.equal((await of('sd-actor')).length, 0);
  }
};
