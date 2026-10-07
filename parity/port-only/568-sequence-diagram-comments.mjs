import {strict as assert} from 'node:assert';
// The parts of a sequence diagram have comments of their own: the bar's
// Comment button starts a thread on the selected participant, attached to the
// pair [diagram part]; it shows as a badge at the part, the bar then says
// View comment, and the part's context menu has the same item.
// Original: board.sequence-diagram.compound.comment.state (UCh, SCh, TCh), the
// Comment item of the part's bar (iEh) and of its context menu (GGg).
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    page.on('console', m => { if (m.type() === 'error') console.log('console:', m.text().slice(0, 400)); });
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    const dispatch = (ns, name, ...args) => page.evaluate(([ns, name, args]) => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow;
      c.apply(flow.dispatch_sync, c.list(c.keyword(ns, name), ...args));
    }, [ns, name, args]);
    const state = () => page.evaluate(() => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow, kw = (n, ns) => c.keyword(ns, n);
      const D = $CLJS.board.sequence_diagram.diagram;
      const db = c.deref(flow.app_db);
      const id = flow.sub(db, kw('item-id', 'items.state.select'));
      const items = c.vals(c.get_in(db, c.vector(kw('items'), id, kw('woc'), kw('items'))));
      const o = c.first(c.filter(o => c._EQ_(c.get_in(o, c.vector(kw('data'), kw('object-type'))), kw('sequence-diagram')) && !c.get(o, kw('deleted')), items));
      const comments = c.into_array(c.filter(o => c._EQ_(c.get(o, kw('item-type')), kw('comment')) && !c.get(o, kw('deleted')), items));
      return {
        diagram: c.str(c.get(o, kw('item-id'))),
        participants: c.into_array(c.map(p => c.str(c.get(p, kw('identifier'))), D.participants(o))),
        rect: c.clj__GT_js(c.get_in(o, c.vector(kw('data'), kw('rect')))),
        comments: comments.map(x => c.into_array(c.map(c.str, c.get_in(x, c.vector(kw('data'), kw('attached-to-id'))))))
      };
    });
    const same = (actual, expected, label) => {
      if (JSON.stringify(actual) !== JSON.stringify(expected)) throw new Error(`${label}: got ${JSON.stringify(actual)}, wanted ${JSON.stringify(expected)}`);
    };

    // A diagram of two participants.
    await dispatch('board.sequence-diagram.compound.tool', 'select-sequence-diagram-tool');
    await settle();
    await page.mouse.move(520, 560);
    await page.mouse.down();
    await page.mouse.move(700, 600, {steps: 6});
    await page.mouse.move(900, 620, {steps: 6});
    await page.mouse.move(1050, 630, {steps: 6});
    await page.mouse.up();
    await settle();
    await page.keyboard.press('Escape');
    await page.mouse.move(1300, 900);
    await settle();
    let s = await state();
    assert.equal(s.participants.length, 2);
    assert.deepEqual(s.comments, []);

    // Select the first participant; its bar's Comment button starts a thread.
    const first = {x: s.rect.x + 96, y: s.rect.y + 20 + 48};
    await page.mouse.click(first.x, first.y);
    await settle();
    await page.mouse.click(first.x, first.y);
    await settle();
    await page.locator('[aria-description="Add comment"]').first().click();
    await settle();
    await page.keyboard.type('Rename this');
    await page.locator('[data-wc="comment-save-button"]').click();
    await settle();
    s = await state();
    same(s.comments, [[s.diagram, s.participants[0]]], 'the thread is on the pair [diagram participant]');
    await page.keyboard.press('Escape');
    await page.mouse.move(1300, 900);
    await page.waitForTimeout(600);
    await checkpoint('commented', {doc: false});

    // Selecting the participant again, the bar says View comment (and the second one still Add).
    await page.mouse.click(first.x, first.y);
    await settle();
    await page.mouse.click(first.x, first.y);
    await settle();
    assert.ok(await page.locator('[aria-description="View comment"]').count(), 'View comment on the commented participant');
    await page.locator('[aria-description="View comment"]').first().click();
    await settle();
    assert.ok(await page.getByText('Rename this').count(), 'the thread opens');
    await checkpoint('thread', {doc: false});
    await page.keyboard.press('Escape');
    await settle();

    // The part's context menu has the item too.
    await page.mouse.click(first.x, first.y);
    await settle();
    await page.mouse.click(first.x, first.y, {button: 'right'});
    await settle();
    assert.ok(await page.getByRole('menuitem', {name: 'View comment'}).count(), 'View comment in the context menu');
    await page.keyboard.press('Escape');
  }
};
