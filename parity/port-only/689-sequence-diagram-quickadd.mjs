import {strict as assert} from 'node:assert';
// A selected sequence diagram offers where to add to it: a "+" at each gap and
// end of its participants adds a participant there, and along a lifeline a pill
// follows the pointer that adds an event to the neighbor (or, at an end, to a
// new participant). Original: LGh with aGh/gGh and KGh/JGh/FGh/IGh.
export default {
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
        events: c.count(D.events(o)),
        centers: c.into_array(c.map(p => { const r = c.get(c.get(pos, c.get(p, kw('identifier'))), kw('rect')); return c.get(r, kw('x')) + c.get(r, kw('width')) / 2; }, D.participants(o))),
        rect: c.clj__GT_js(c.get_in(o, c.vector(kw('data'), kw('rect'))))
      };
    });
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
    assert.equal(d.names.length, 3);
    const events0 = d.events;
    // Select the diagram, then move the pointer over it.
    await page.mouse.click(d.rect.x + d.centers[1], d.rect.y + 68);
    await settle();
    await page.mouse.move(d.rect.x + d.centers[0] + 30, d.rect.y + 70, {steps: 3});
    await page.waitForTimeout(400);
    assert.ok(await page.locator('[data-wc="sd-add-participant-0"]').count(), 'a plus before the first participant');
    assert.ok(await page.locator('[data-wc="sd-add-participant-1"]').count(), 'a plus between the first two');
    await checkpoint('slots', {doc: false});

    // The lifeline of the first participant, below its box: a pill follows the pointer.
    await page.mouse.move(d.rect.x + d.centers[0], d.rect.y + 124, {steps: 4});
    await page.waitForTimeout(300);
    assert.ok(await page.locator('[data-wc="sd-event-pill"]').count(), 'the pill along the lifeline');
    await checkpoint('pill', {doc: false});
    await page.mouse.move(d.rect.x + d.centers[0] + 12, d.rect.y + 124, {steps: 3});
    await page.waitForTimeout(200);
    await page.mouse.down();
    await page.mouse.up();
    await settle();
    d = await diagram();
    assert.equal(d.events, events0 + 1, 'an event was added');

    // (The new event is open for its text.) A plus adds a participant at its place.
    await page.keyboard.press('Escape');
    await settle();
    d = await diagram();
    await page.mouse.click(d.rect.x + d.centers[2], d.rect.y + 68);
    await settle();
    await page.waitForTimeout(400);
    const gap = {x: d.rect.x + (d.centers[0] + d.centers[1]) / 2, y: d.rect.y + 73};
    await page.mouse.move(gap.x - 40, gap.y + 20, {steps: 3});
    await page.waitForTimeout(300);
    await page.mouse.move(gap.x, gap.y, {steps: 3});
    await page.waitForTimeout(200);
    await checkpoint('before-plus', {doc: false});
    await page.mouse.down();
    await page.mouse.up();
    await settle();
    d = await diagram();
    assert.equal(d.names.length, 4, 'a participant was added: ' + JSON.stringify(d.names));
  }
};
