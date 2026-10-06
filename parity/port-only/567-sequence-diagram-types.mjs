import {strict as assert} from 'node:assert';
// A participant of a sequence diagram has a type, picked in its context bar:
// an actor, database, boundary, control, queue or collections shows its icon
// beside its name, a plain participant none.
// Original: M6e, K8e (the type icons), vEh/sEh (the picker) and G7e (the icon beside the name).
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    page.on('console', m => { if (m.type() === 'error') console.log('console:', m.text().slice(0, 400)); });
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    const dispatch = (ns, name, ...args) => page.evaluate(([ns, name, args]) => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow;
      c.apply(flow.dispatch_sync, c.list(c.keyword(ns, name), ...args));
    }, [ns, name, args]);
    // The type and icon of the diagram's participants (the icon is in what the diagram draws).
    const participants = () => page.evaluate(() => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow, kw = (n, ns) => c.keyword(ns, n);
      const D = $CLJS.board.sequence_diagram.diagram;
      const db = c.deref(flow.app_db);
      const id = flow.sub(db, kw('item-id', 'items.state.select'));
      const o = c.first(c.filter(o => c._EQ_(c.get_in(o, c.vector(kw('data'), kw('object-type'))), kw('sequence-diagram')) && !c.get(o, kw('deleted')),
        c.vals(c.get_in(db, c.vector(kw('items'), id, kw('woc'), kw('items'))))));
      const gfx = JSON.stringify(c.clj__GT_js(c.get_in(o, c.vector(kw('data'), kw('gfx')))));
      return {
        types: c.into_array(c.map(p => c.name(D.participant_type(o, c.get(p, kw('identifier')))), D.participants(o))),
        icons: [...gfx.matchAll(/"data-icon-name":"([^"]+)"/g)].map(m => m[1]),
        rect: c.clj__GT_js(c.get_in(o, c.vector(kw('data'), kw('rect'))))
      };
    });
    const same = (actual, expected, label) => {
      if (JSON.stringify(actual) !== JSON.stringify(expected)) throw new Error(`${label}: got ${JSON.stringify(actual)}, wanted ${JSON.stringify(expected)}`);
    };

    // A diagram of two participants: the tool, dragged out a little over 256px.
    await dispatch('board.sequence-diagram.compound.tool', 'select-sequence-diagram-tool');
    await settle();
    await page.mouse.move(520, 560);
    await page.mouse.down();
    await page.mouse.move(700, 600, {steps: 6});
    await page.mouse.move(900, 620, {steps: 6});
    await page.mouse.move(1050, 630, {steps: 6});
    await page.mouse.up();
    await settle();
    same((await participants()).types, ['participant', 'participant'], 'plain participants');
    same((await participants()).icons, [], 'no icons');
    await page.keyboard.press('Escape');
    await page.mouse.move(1300, 900);
    await settle();

    // Select the diagram, then its first participant.
    const {rect} = await participants();
    const first = {x: rect.x + 96, y: rect.y + 20 + 48};
    await page.mouse.click(first.x, first.y);
    await settle();
    await page.mouse.click(first.x, first.y);
    await settle();

    // The context bar's type picker sets its type.
    await page.locator('[aria-description="Participant type"]').first().click();
    await settle();
    await checkpoint('type-menu', {doc: false});
    await page.locator('[aria-description="Database"]').first().click();
    await settle();
    await page.mouse.move(1300, 900);
    await page.waitForTimeout(600);
    let p = await participants();
    same(p.types, ['database', 'participant'], 'database');
    same(p.icons, ['database'], 'its icon');
    await checkpoint('database', {doc: false});

    // Another type replaces the icon; the plain participant takes it away.
    await page.locator('[aria-description="Participant type"]').first().click();
    await settle();
    await page.locator('[aria-description="Actor"]').first().click();
    await settle();
    p = await participants();
    same(p.types, ['actor', 'participant'], 'actor');
    same(p.icons, ['user'], 'an actor\'s icon');
    await page.locator('[aria-description="Participant type"]').first().click();
    await settle();
    await page.locator('[aria-description="Participant"]').first().click();
    await settle();
    p = await participants();
    same(p.types, ['participant', 'participant'], 'plain again');
    same(p.icons, [], 'no icon again');

    // Undo brings the actor back.
    await page.keyboard.press('Control+z');
    await settle();
    same((await participants()).types, ['actor', 'participant'], 'undone');
    await page.mouse.move(1300, 900);
    await page.waitForTimeout(500);
    await checkpoint('actor', {doc: false});
  }
};
