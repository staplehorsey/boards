import {strict as assert} from 'node:assert';
// A participant of a sequence diagram is dragged along the row to another
// place: while it is dragged the others take their new places and it is drawn
// at the pointer; dropped, it stays there (and undo takes it back). Pressed on
// with Alt held, a copy is dragged. Pressed and let go, a selected participant
// is edited.
// Original: board.sequence-diagram.compound (oFh, Zdn, pCh, XEh, vDh).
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
      return {
        names: c.into_array(c.map(p => D.text_of(c.get(p, kw('content'))), D.participants(o))),
        centers: c.into_array(c.map(p => { const r = c.get(c.get(pos, c.get(p, kw('identifier'))), kw('rect')); return c.get(r, kw('x')) + c.get(r, kw('width')) / 2; }, D.participants(o))),
        rect: c.clj__GT_js(c.get_in(o, c.vector(kw('data'), kw('rect')))),
        drag: c.get_in(o, c.vector(kw('data'), kw('drag'))) != null,
        selected: c.clj__GT_js(c.get(c.get(db, kw('sub-selection', 'board.compound.selection')), c.get(o, kw('item-id'))))
      };
    });
    const same = (actual, expected, label) => {
      if (JSON.stringify(actual) !== JSON.stringify(expected)) throw new Error(`${label}: got ${JSON.stringify(actual)}, wanted ${JSON.stringify(expected)}`);
    };

    // A diagram of three participants.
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
    same(d.names, ['Participant 1', 'Participant 2', 'Participant 3'], 'three participants');
    const screen = i => ({x: d.rect.x + d.centers[i], y: d.rect.y + 68});

    // Select the diagram, then the first participant.
    await page.mouse.click(screen(0).x, screen(0).y);
    await settle();
    await page.waitForTimeout(600);   // (Not a double click, which edits.)
    await page.mouse.click(screen(0).x, screen(0).y);
    await settle();
    await page.waitForTimeout(600);
    same((await diagram()).selected['sub-object-type'], 'participant', 'selected');

    // Drag the first one past the second: the second takes its place while it is held.
    const first = screen(0), third = screen(2);
    await page.mouse.move(first.x, first.y);
    await page.mouse.down();
    await page.mouse.move(first.x + 100, first.y, {steps: 6});
    await page.mouse.move(screen(1).x + 20, first.y, {steps: 6});
    await page.waitForTimeout(300);
    const held = await diagram();
    same(held.names.slice(0, 2), ['Participant 1', 'Participant 2'], 'the order is kept while it is held');
    assert.ok(!held.drag, 'the drag is only in how it is drawn');
    await checkpoint('dragging', {doc: false});
    await page.mouse.move(third.x, first.y, {steps: 6});
    await page.mouse.up();
    await settle();
    await page.mouse.move(1300, 900);
    await page.waitForTimeout(400);
    same((await diagram()).names, ['Participant 2', 'Participant 3', 'Participant 1'], 'dropped at the end');
    same((await diagram()).selected['sub-object-type'], 'participant', 'still selected');
    await checkpoint('dropped', {doc: false});

    // Undo takes it back.
    await page.keyboard.press('Control+z');
    await settle();
    same((await diagram()).names, ['Participant 1', 'Participant 2', 'Participant 3'], 'undone');

    // A press and release on the selected participant edits it.
    d = await diagram();
    await page.mouse.click(screen(0).x, screen(0).y);
    await settle();
    await page.mouse.click(screen(0).x, screen(0).y);
    await settle();
    await page.keyboard.type('Client');
    await page.keyboard.press('Escape');
    await settle();
    same((await diagram()).names[0], 'Client', 'edited by a click');

    // With Alt held, a copy is dragged to the end; the first stays.
    d = await diagram();
    await page.keyboard.down('Alt');
    await page.mouse.move(screen(0).x, screen(0).y);
    await page.mouse.down();
    await page.mouse.move(screen(0).x + 80, screen(0).y, {steps: 6});
    await page.mouse.move(screen(2).x + 280, screen(0).y, {steps: 8});
    await page.mouse.up();
    await page.keyboard.up('Alt');
    await settle();
    same((await diagram()).names, ['Client', 'Participant 2', 'Participant 3', 'Client'], 'a copy at the end');
    await page.mouse.move(1300, 900);
    await page.waitForTimeout(400);
    await checkpoint('copied', {doc: false});
  }
};
