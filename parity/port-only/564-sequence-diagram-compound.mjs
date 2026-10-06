import {strict as assert} from 'node:assert';
// A sequence diagram placed with its tool: a click makes one participant,
// dragging out makes more; a part is edited, added to and moved with the
// keyboard.
// Original: board.sequence-diagram.compound.* and the :kb-mode/sequence-diagram shortcuts.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    page.on('console', m => { if (m.type() === 'error') console.log('console:', m.text().slice(0, 400)); });
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    const dispatch = (ns, name, ...args) => page.evaluate(([ns, name, args]) => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow;
      c.apply(flow.dispatch_sync, c.list(c.keyword(ns, name), ...args));
    }, [ns, name, args]);
    const diagrams = () => page.evaluate(() => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow, kw = (n, ns) => c.keyword(ns, n);
      const D = $CLJS.board.sequence_diagram.diagram;
      const db = c.deref(flow.app_db);
      const id = flow.sub(db, kw('item-id', 'items.state.select'));
      const type = o => { const t = c.get_in(o, c.vector(kw('data'), kw('object-type'))); return t ? c.name(t) : ''; };
      const sub = c.deref(flow.app_db) && flow.sub(db, kw('sub-selection', 'board.compound.selection'));
      return c.into_array(c.map(o => JSON.stringify({
        id: c.str(c.get(o, kw('item-id'))),
        rect: c.clj__GT_js(c.get_in(o, c.vector(kw('data'), kw('rect')))),
        selected: sub ? c.clj__GT_js(c.get(sub, c.get(o, kw('item-id')))) : null,
        participants: c.into_array(c.map(p => D.text_of(c.get(p, kw('content'))), D.participants(o))),
        events: c.into_array(c.map(e => JSON.stringify({
          text: D.text_of(c.get(e, kw('content'))),
          dashed: (v => v ? c.name(v) === 'dashes' : false)(c.get_in(e, c.vector(kw('style'), kw('deco')))),
          from: D.participant_index(o, c.get(e, kw('from'))), to: D.participant_index(o, c.get(e, kw('to')))}), D.events(o)))}),
        c.filter(o => type(o) === 'sequence-diagram' && !c.get(o, kw('deleted')),
          c.vals(c.get_in(db, c.vector(kw('items'), id, kw('woc'), kw('items'))))))).map(x => { const d = JSON.parse(x); d.events = d.events.map(JSON.parse); return d; });
    });
    const same = (actual, expected, label) => {
      if (JSON.stringify(actual) !== JSON.stringify(expected)) throw new Error(`${label}: got ${JSON.stringify(actual)}, wanted ${JSON.stringify(expected)}`);
    };
    const only = async () => { const d = await diagrams(); assert.equal(d.length, 1, 'one diagram: ' + d.length); return d[0]; };
    const idle = async () => { await page.mouse.move(1300, 900); await page.waitForTimeout(300); };

    // A click places a diagram of one participant.
    await dispatch('board.sequence-diagram.compound.tool', 'select-sequence-diagram-tool');
    await settle();
    await page.mouse.click(940, 150);
    await settle();
    let d = await only();
    assert.deepEqual(d.participants, ['Participant 1']);
    assert.equal(d.events.length, 0);
    assert.equal(d.rect.width, 192, 'as wide as a participant');
    await idle();
    await checkpoint('one-participant', {doc: false});

    // Dragging out to the right makes a participant for each 256px.
    await dispatch('board.sequence-diagram.compound.tool', 'select-sequence-diagram-tool');
    await settle();
    await page.mouse.move(520, 560);
    await page.mouse.down();
    await page.mouse.move(700, 600, {steps: 6});
    await page.mouse.move(1250, 640, {steps: 10});
    await page.mouse.up();
    await settle();
    const all = await diagrams();
    assert.equal(all.length, 2, 'a second diagram');
    const second = all.find(x => x.participants.length > 1);
    assert.ok(second, 'with several participants');
    assert.equal(second.participants.length, 3, 'three participants: ' + JSON.stringify(second.participants));
    await page.keyboard.press('Escape');
    await idle();
    await checkpoint('three-participants', {doc: false});

    // A click selects the diagram, another on a participant selects it; Enter edits its name.
    const target = () => diagrams().then(all => all.find(x => x.participants.length > 1));
    const box = async index => { const d = await target(); return {x: d.rect.x + 96 + 256 * index, y: d.rect.y + 20 + 48}; };
    let b = await box(1);
    await page.mouse.click(b.x, b.y);
    await settle();
    await page.mouse.click(b.x, b.y);
    await settle();
    let sel = (await target()).selected;
    assert.equal(sel?.['sub-object-type'], 'participant', 'a participant is selected: ' + JSON.stringify(sel));
    await page.keyboard.press('Enter');
    await settle();
    await page.keyboard.type('Server');
    await page.keyboard.press('Escape');
    await settle();
    same((await target()).participants, ['Participant 1', 'Server', 'Participant 3'], 'renamed');
    await idle();
    await checkpoint('renamed', {doc: false});

    // Cmd+Enter adds an event from the selected participant to the next, opened for its text.
    await page.keyboard.press('Control+Enter');
    await settle();
    await page.keyboard.type('hello');
    await page.keyboard.press('Escape');
    await settle();
    let d2 = await target();
    assert.equal(d2.events.length, 1, 'an event');
    same([d2.events[0].text, d2.events[0].from, d2.events[0].to], ['hello', 1, 2], 'the event');
    assert.equal(d2.selected?.['sub-object-type'], 'event', 'the event is selected');
    await idle();
    await checkpoint('event-added', {doc: false});

    // - dashes it, f flips it, Shift+Left slides it, Alt+Right shifts its first end.
    await page.keyboard.press('-');
    await settle();
    assert.equal((await target()).events[0].dashed, true, 'dashed');
    await page.keyboard.press('f');
    await settle();
    d2 = await target();
    same([d2.events[0].from, d2.events[0].to], [2, 1], 'flipped');
    await page.keyboard.press('Shift+ArrowLeft');
    await settle();
    d2 = await target();
    same([d2.events[0].from, d2.events[0].to], [1, 0], 'slid left');
    await page.keyboard.press('Alt+ArrowRight');
    await settle();
    d2 = await target();
    same([d2.events[0].from, d2.events[0].to], [2, 0], 'its first end moved right');
    await idle();
    await checkpoint('event-changed', {doc: false});

    // Arrows walk the parts: up from the event to the first participant; Alt+Left adds a participant before it.
    await page.keyboard.press('ArrowUp');
    await settle();
    sel = (await target()).selected;
    assert.equal(sel?.['sub-object-type'], 'participant');
    await page.keyboard.press('Alt+ArrowLeft');
    await settle();
    await page.keyboard.type('Client');
    await page.keyboard.press('Escape');
    await settle();
    d2 = await target();
    assert.equal(d2.participants.length, 4);
    assert.equal(d2.participants[0], 'Client', 'added at the left');

    // Delete removes the selected part; undo brings it back.
    await page.keyboard.press('Delete');
    await settle();
    assert.equal((await target()).participants.length, 3, 'deleted');
    await page.keyboard.press('Control+z');
    await settle();
    assert.equal((await target()).participants.length, 4, 'undone');
    await page.keyboard.press('Escape');
    await idle();
    await checkpoint('edited', {doc: false});
  }
};
