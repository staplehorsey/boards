import {strict as assert} from 'node:assert';
// Stacks in the notes mode hold notes: the plus button adds one at the top,
// Shift+Enter on a note in a stack adds another, and Expand card (Ctrl+Enter)
// opens the selected one.
// Original: board.plan.stack.state/add-note-to-stack, the :kb-mode/note shortcuts.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    page.on('console', m => { if (m.type() === 'error') console.log('console:', m.text().slice(0, 400)); });
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.evaluate(() => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow, kw = (n, ns) => c.keyword(ns, n);
      const id = flow.sub(c.deref(flow.app_db), kw('item-id', 'items.state.select'));
      c.apply(flow.dispatch_sync, c.list(kw('update-item', 'items.state.ops'), id,
        item => c.assoc_in(item, c.vector(kw('data'), kw('template?')), true)));
    });
    await settle();
    const objects = () => page.evaluate(() => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow, kw = (n, ns) => c.keyword(ns, n);
      const db = c.deref(flow.app_db);
      const id = flow.sub(db, kw('item-id', 'items.state.select'));
      const obj = $CLJS.board.plan.note.object;
      const type = o => { const t = c.get_in(o, c.vector(kw('data'), kw('object-type'))); return t ? c.name(t) : ''; };
      return c.into_array(c.map(o => JSON.stringify({
        type: type(o), title: type(o) === 'note' ? obj.title_of(o) : null,
        parent: c.str(c.get_in(o, c.vector(kw('data'), kw('parent-object-id')))), id: c.str(c.get(o, kw('item-id'))),
        rect: c.clj__GT_js(c.get_in(o, c.vector(kw('data'), kw('rect'))))}),
        c.filter(o => ['note', 'stack'].includes(type(o)) && !c.get(o, kw('deleted')), c.vals(c.get_in(db, c.vector(kw('items'), id, kw('woc'), kw('items'))))))).map(JSON.parse);
    });
    await page.keyboard.press('Shift+C');
    await settle();
    await page.locator('[aria-label="Add stack"]').first().click();
    await settle();
    await page.mouse.click(520, 120);
    await settle();
    await page.keyboard.type('Ideas');
    await page.keyboard.press('Escape');
    await settle();
    let list = await objects();
    const stack = list.find(o => o.type === 'stack');
    assert.ok(stack, 'a stack');
    await page.mouse.move(1300, 900);
    await page.waitForTimeout(400);
    await checkpoint('stack', {doc: false});

    // The plus button (the board's top is 48px down the page) adds a note at the top, opened for its title.
    await page.mouse.move(stack.rect.x + 30, stack.rect.y + 30 + 48, {steps: 4});
    await settle();
    await page.mouse.click(stack.rect.x + 30, stack.rect.y + 30 + 48);
    await settle();
    await page.keyboard.type('One');
    await page.keyboard.press('Escape');
    await settle();
    list = await objects();
    let notes = list.filter(o => o.type === 'note');
    assert.equal(notes.length, 1, 'a note');
    assert.equal(notes[0].parent, stack.id, 'in the stack');
    assert.equal(notes[0].title, 'One');
    await page.mouse.move(1300, 900);
    await page.waitForTimeout(400);
    await checkpoint('one-in-stack', {doc: false});

    // Shift+Enter on it adds another, which comes first.
    await page.keyboard.press('Shift+Enter');
    await settle();
    await page.keyboard.type('Two');
    await page.keyboard.press('Escape');
    await settle();
    notes = (await objects()).filter(o => o.type === 'note');
    assert.equal(notes.length, 2, 'two notes');
    assert.ok(notes.every(n => n.parent === stack.id));
    const [first, second] = [...notes].sort((a, b) => a.rect.y - b.rect.y || a.rect.x - b.rect.x);
    assert.equal(first.title, 'Two', 'the new one is at the top');
    assert.equal(second.title, 'One');
    await page.mouse.move(1300, 900);
    await page.waitForTimeout(400);
    await checkpoint('two-in-stack', {doc: false});

    // The stack panel lists the notes (the stack hides them on the canvas); a click on one opens it.
    await page.evaluate(id => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow;
      c.apply(flow.dispatch_sync, c.list(c.keyword('board.plan.stack.panel-state', 'open-panel'), c.uuid(id)));
    }, stack.id);
    await settle();
    const rows = page.locator('[data-wc="stack-panel-note"]');
    assert.equal(await rows.count(), 2, 'both notes in the panel');
    assert.deepEqual(await rows.locator('tspan').allTextContents(), ['Two', 'One'], 'in the stack\'s order');
    await page.mouse.move(1300, 900);
    await page.waitForTimeout(400);
    await checkpoint('stack-panel', {doc: false});
    await rows.first().locator('svg').click();
    await settle();
    await page.getByRole('dialog').waitFor({timeout: 5000});
    assert.equal(await page.getByRole('dialog').getByLabel('Title').inputValue(), 'Two', 'the note opens');
  }
};
