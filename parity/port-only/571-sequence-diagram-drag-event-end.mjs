import {strict as assert} from 'node:assert';
// The ends of a selected event of a sequence diagram have handles: dragging
// one to another participant moves that end there (the participant it would
// go to is outlined while it is dragged), and undo takes it back. A press
// at an end of any event of the selected diagram does the same.
// Original: board.sequence-diagram.compound (eFh, dFh, lDh, RCh) and the
// handles of QGh and UGh.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    page.on('console', m => { if (m.type() === 'error') console.log('console:', m.text().slice(0, 400)); });
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    const dispatch = (ns, name, ...args) => page.evaluate(([ns, name, args]) => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow;
      c.apply(flow.dispatch_sync, c.list(c.keyword(ns, name), ...args));
    }, [ns, name, args]);
    const diagram = () => page.evaluate(() => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow, kw = (n, ns) => c.keyword(ns, n);
      const D = $CLJS.board.sequence_diagram.diagram;
      const db = c.deref(flow.app_db);
      const id = flow.sub(db, kw('item-id', 'items.state.select'));
      const o = c.first(c.filter(o => c._EQ_(c.get_in(o, c.vector(kw('data'), kw('object-type'))), kw('sequence-diagram')) && !c.get(o, kw('deleted')),
        c.vals(c.get_in(db, c.vector(kw('items'), id, kw('woc'), kw('items'))))));
      const pos = D.positions(o);
      const rect = pid => c.clj__GT_js(c.get(c.get(pos, pid), kw('rect')));
      return {
        centers: c.into_array(c.map(p => { const r = c.get(c.get(pos, c.get(p, kw('identifier'))), kw('rect')); return c.get(r, kw('x')) + c.get(r, kw('width')) / 2; }, D.participants(o))),
        events: c.into_array(c.map(e => ({text: D.text_of(c.get(e, kw('content'))), from: D.participant_index(o, c.get(e, kw('from'))), to: D.participant_index(o, c.get(e, kw('to'))), rect: rect(c.get(e, kw('identifier')))}), D.events(o))),
        rect: c.clj__GT_js(c.get_in(o, c.vector(kw('data'), kw('rect')))),
        selected: c.clj__GT_js(c.get(c.get(db, kw('sub-selection', 'board.compound.selection')), c.get(o, kw('item-id'))))
      };
    });
    const same = (actual, expected, label) => {
      if (JSON.stringify(actual) !== JSON.stringify(expected)) throw new Error(`${label}: got ${JSON.stringify(actual)}, wanted ${JSON.stringify(expected)}`);
    };
    const summary = d => d.events.map(e => `${e.text}:${e.from}>${e.to}`);

    // A diagram of three participants with two events between the first two.
    await dispatch('board.sequence-diagram.compound.tool', 'select-sequence-diagram-tool');
    await settle();
    await page.mouse.move(520, 560);
    await page.mouse.down();
    await page.mouse.move(700, 600, {steps: 6});
    await page.mouse.move(1250, 640, {steps: 10});
    await page.mouse.up();
    await settle();
    await page.keyboard.press('Escape');
    await page.mouse.move(1300, 900);
    await settle();
    let d = await diagram();
    await page.mouse.click(d.rect.x + d.centers[0], d.rect.y + 68);
    await settle();
    await page.waitForTimeout(700);
    await page.mouse.click(d.rect.x + d.centers[0], d.rect.y + 68);
    await settle();
    for (const text of ['one', 'two']) {
      await page.keyboard.press('Control+Enter');
      await settle();
      await page.waitForTimeout(300);
      await page.keyboard.type(text);
      await page.keyboard.press('Escape');
      await settle();
    }
    d = await diagram();
    same(summary(d), ['one:0>1', 'two:0>1'], 'two events');
    same(d.selected['sub-object-type'], 'event', 'the second is selected');
    await page.mouse.move(1300, 900);
    await page.waitForTimeout(500);
    await checkpoint('selected-event', {doc: false});

    // The handle at its second end goes to the third participant.
    const end = (e, which) => ({x: d.rect.x + (which === 'from' ? d.centers[e.from] : d.centers[e.to]), y: d.rect.y + e.rect.y + e.rect.height / 2 + 48});
    const to = end(d.events[1], 'to');
    assert.ok(await page.locator('[data-wc="event-endpoint-handle"]').count() >= 2, 'the selected event has handles at its ends');
    await page.mouse.move(to.x, to.y);
    await page.mouse.down();
    await page.mouse.move(to.x + 100, to.y, {steps: 5});
    await page.mouse.move(d.rect.x + d.centers[2], to.y, {steps: 6});
    await page.waitForTimeout(300);
    await checkpoint('dragging-end', {doc: false});
    await page.mouse.up();
    await settle();
    await page.mouse.move(1300, 900);
    await page.waitForTimeout(400);
    d = await diagram();
    same(summary(d), ['one:0>1', 'two:0>2'], 'the end went to the third participant');
    await checkpoint('end-moved', {doc: false});
    await page.keyboard.press('Control+z');
    await settle();
    same(summary(await diagram()), ['one:0>1', 'two:0>1'], 'undone');

    // A press at an end of another event does the same, with no handle in the way.
    d = await diagram();
    const first = end(d.events[0], 'from');
    await page.mouse.move(first.x, first.y);
    await page.mouse.down();
    await page.mouse.move(first.x + 100, first.y, {steps: 5});
    await page.mouse.move(d.rect.x + d.centers[1], first.y, {steps: 6});
    await page.waitForTimeout(300);
    await page.mouse.up();
    await settle();
    // (Its first end is on the second participant, as its second: a message to oneself.)
    same(summary(await diagram()), ['one:1>1', 'two:0>1'], 'the first end of the first event moved');
  }
};
