import {strict as assert} from 'node:assert';
// An event of a sequence diagram is dragged down the lifelines to another
// place among the events, and sideways to other participants (it spans as
// many as it did); dropped, it stays there (and undo takes it back).
// Original: board.sequence-diagram.compound (oFh, Zdn, YEh, aFh, cFh).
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
      const rect = e => c.clj__GT_js(c.get(c.get(pos, c.get(e, kw('identifier'))), kw('rect')));
      return {
        names: c.into_array(c.map(p => D.text_of(c.get(p, kw('content'))), D.participants(o))),
        centers: c.into_array(c.map(p => { const r = c.get(c.get(pos, c.get(p, kw('identifier'))), kw('rect')); return c.get(r, kw('x')) + c.get(r, kw('width')) / 2; }, D.participants(o))),
        events: c.into_array(c.map(e => ({text: D.text_of(c.get(e, kw('content'))), from: D.participant_index(o, c.get(e, kw('from'))), to: D.participant_index(o, c.get(e, kw('to'))), rect: rect(e)}), D.events(o))),
        rect: c.clj__GT_js(c.get_in(o, c.vector(kw('data'), kw('rect')))),
        selected: c.clj__GT_js(c.get(c.get(db, kw('sub-selection', 'board.compound.selection')), c.get(o, kw('item-id'))))
      };
    });
    const same = (actual, expected, label) => {
      if (JSON.stringify(actual) !== JSON.stringify(expected)) throw new Error(`${label}: got ${JSON.stringify(actual)}, wanted ${JSON.stringify(expected)}`);
    };
    const summary = d => d.events.map(e => `${e.text}:${e.from}>${e.to}`);

    // A diagram of three participants with three events between the first two.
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
    await page.mouse.click(d.rect.x + d.centers[0], d.rect.y + 68);
    await settle();
    for (const text of ['one', 'two', 'three']) {
      await page.keyboard.press('Control+Enter');
      await settle();
      await page.waitForTimeout(300);
      await page.keyboard.type(text);
      await page.keyboard.press('Escape');
      await settle();
    }
    d = await diagram();
    same(summary(d), ['one:0>1', 'two:0>1', 'three:0>1'], 'three events');
    await page.keyboard.press('Escape');
    await page.mouse.move(1300, 900);
    await settle();
    // (An event is hit along its line, away from its ends, which have handles; its bar can be over the middle of it.)
    const spot = (e, f = 0.5) => ({x: d.rect.x + e.rect.x + e.rect.width * f, y: d.rect.y + e.rect.y + e.rect.height / 2 + 48});
    const pick = async index => {
      const p = spot(d.events[index]);
      // (The diagram may be selected or not, with a part or not: click until the event is the one selected.
      // Two quick clicks would be a double click, which edits.)
      for (let i = 0; i < 3 && (await diagram()).selected?.['sub-object-type'] !== 'event'; i++) {
        await page.mouse.click(p.x, p.y);
        await settle();
        await page.waitForTimeout(700);
      }
      same((await diagram()).selected?.['sub-object-type'], 'event', 'an event is selected');
      return p;
    };

    // Dragged sideways by its middle it spans the next two participants. With the diagram selected and no
    // part, a press on an event selects it and drags it at once (and no bar is over it).
    await page.keyboard.press('Escape');
    await page.mouse.move(1300, 900);
    await settle();
    await page.mouse.click(d.rect.x + 10, d.rect.y + 48 + 250);
    await settle();
    await page.waitForTimeout(700);
    same((await diagram()).selected, null, 'the diagram is selected, no part');
    await page.mouse.move(1300, 900);
    await page.waitForTimeout(800);
    // (Near its left end, clear of the bar over its middle and of the handle at the end.)
    let p = spot(d.events[1], 0.125);
    await page.mouse.move(p.x, p.y);
    await page.mouse.down();
    await page.mouse.move(p.x + 100, p.y, {steps: 5});
    await page.mouse.move(p.x + (d.centers[2] - d.centers[0]) * 0.9, p.y, {steps: 8});
    await page.waitForTimeout(300);
    await checkpoint('sliding', {doc: false});
    await page.mouse.up();
    await settle();
    d = await diagram();
    same(summary(d), ['one:0>1', 'two:1>2', 'three:0>1'], 'slid one participant right');
    await page.mouse.move(1300, 900);
    await page.waitForTimeout(400);
    await checkpoint('slid', {doc: false});
    // Select the first event and drag it below the last.
    p = await pick(0);
    same((await diagram()).selected['sub-object-type'], 'event', 'an event is selected');
    await checkpoint('picked', {doc: false});
    const last = spot(d.events[2]);
    await page.mouse.move(p.x, p.y);
    await page.mouse.down();
    await page.mouse.move(p.x, p.y + 40, {steps: 5});
    await page.mouse.move(p.x, last.y + 30, {steps: 8});
    await page.waitForTimeout(300);
    same(summary(await diagram()), ['one:0>1', 'two:1>2', 'three:0>1'], 'the order is kept while it is held');
    await checkpoint('dragging', {doc: false});
    await page.mouse.up();
    await settle();
    await page.mouse.move(1300, 900);
    await page.waitForTimeout(400);
    d = await diagram();
    same(summary(d), ['two:1>2', 'three:0>1', 'one:0>1'], 'dropped at the end');
    same(d.selected['sub-object-type'], 'event', 'still selected');
    await checkpoint('dropped', {doc: false});
    await page.keyboard.press('Control+z');
    await settle();
    d = await diagram();
    same(summary(d), ['one:0>1', 'two:1>2', 'three:0>1'], 'undone');

  }
};
