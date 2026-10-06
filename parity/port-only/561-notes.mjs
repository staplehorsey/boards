import {strict as assert} from 'node:assert';
// The notes mode (the cards a template has instead of tasks): the card mode
// shows the card tool, a double click on the canvas adds a note, its title is
// typed, Expand card opens its modal, and the note's data follows.
// Original: board.plan.note.state, board.plan.note.canvas, board.plan.note.views.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    page.on('console', m => { if (m.type() === 'error') console.log('console:', m.text().slice(0, 400)); });
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    // Notes are what the card mode offers where there are no tasks: on a template.
    await page.evaluate(() => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow, kw = (n, ns) => c.keyword(ns, n);
      const id = flow.sub(c.deref(flow.app_db), kw('item-id', 'items.state.select'));
      c.apply(flow.dispatch_sync, c.list(kw('update-item', 'items.state.ops'), id,
        item => c.assoc_in(item, c.vector(kw('data'), kw('template?')), true)));
    });
    await settle();
    const same = (actual, expected, label) => {
      if (JSON.stringify(actual) !== JSON.stringify(expected)) throw new Error(`${label}: got ${JSON.stringify(actual)}, wanted ${JSON.stringify(expected)}`);
    };
    const notes = () => page.evaluate(() => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow, kw = (n, ns) => c.keyword(ns, n);
      const db = c.deref(flow.app_db);
      const id = flow.sub(db, kw('item-id', 'items.state.select'));
      const obj = $CLJS.board.plan.note.object;
      const items = c.vals(c.get_in(db, c.vector(kw('items'), id, kw('woc'), kw('items'))));
      return c.into_array(c.map(o => JSON.stringify({
        title: obj.title_of(o), description: obj.description_text(o), color: c.name(obj.color(o)),
        width: c.get_in(o, c.vector(kw('data'), kw('rect'), kw('width'))), size: c.name(obj.card_size(o)),
        tags: c.into_array(c.map(b => c.name(c.get(c.second(b), kw('tag'))), obj.description_blocks(o))),
        rect: c.clj__GT_js(c.get_in(o, c.vector(kw('data'), kw('rect'))))}),
        c.filter(o => c._EQ_(c.get_in(o, c.vector(kw('data'), kw('object-type'))), kw('note')) && !c.get(o, kw('deleted')), items)));
    }).then(list => list.map(JSON.parse));
    await page.keyboard.press('Shift+C');
    await settle();
    await page.mouse.move(700, 300);
    await page.waitForTimeout(500);
    await checkpoint('notes-mode', {doc: false});
    assert.ok(await page.locator('[aria-label="Add card"]').count(), 'the card tool is on the toolbar');

    // A double click on empty canvas adds a note, opened for its title.
    await page.mouse.dblclick(900, 700);
    await settle();
    await page.keyboard.type('First note');
    await page.waitForTimeout(300);
    await checkpoint('typing', {doc: false});
    await page.keyboard.press('Escape');
    await settle();
    let list = await notes();
    assert.equal(list.length, 1, 'one note');
    assert.equal(list[0].title, 'First note');
    assert.equal(list[0].color, 'blue');
    assert.equal(list[0].width, 216);
    assert.equal(list[0].size, 'm');
    await page.mouse.move(1300, 900);
    await page.waitForTimeout(500);
    await checkpoint('added', {doc: false});

    // Ctrl+Enter expands the selected note: its modal edits the title and description.
    await page.keyboard.press('Control+Enter');
    await settle();
    const dialog = page.getByRole('dialog');
    await dialog.waitFor({timeout: 5000});
    await checkpoint('modal', {doc: false});
    await dialog.getByLabel('Title').fill('Renamed note');
    // The description is rich text: markdown shortcuts make a list.
    await dialog.locator('[data-wc="note-description"]').click();
    await page.keyboard.type('Some details');
    await page.keyboard.press('Enter');
    await page.keyboard.type('* an item');
    await settle();
    await checkpoint('rich-description', {doc: false});
    await dialog.getByLabel('Title').click();
    await settle();

    // A thread on the note, and a reply to it.
    const comments = () => page.evaluate(() => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow, kw = (n, ns) => c.keyword(ns, n);
      const db = c.deref(flow.app_db);
      const id = flow.sub(db, kw('item-id', 'items.state.select'));
      const items = c.vals(c.get_in(db, c.vector(kw('items'), id, kw('woc'), kw('items'))));
      return c.count(c.filter(o => c.get_in(o, c.vector(kw('data'), kw('attached-to-id'))) != null && !c.get(o, kw('deleted')), items))
        + c.count(c.filter(o => c.get_in(o, c.vector(kw('data'), kw('thread-id'))) != null && !c.get(o, kw('deleted')), items));
    });
    await dialog.getByRole('button', {name: 'Start a new thread…'}).click();
    await settle();
    await page.keyboard.type('Looks good');
    await dialog.getByRole('button', {name: 'Comment', exact: true}).click();
    await settle();
    assert.ok(await comments() >= 1, 'a thread: ' + await comments());
    const before = await comments();
    await dialog.locator('[data-wc="note-reply"]').click();
    await settle();
    await page.keyboard.type('Thanks');
    await dialog.getByRole('button', {name: 'Comment', exact: true}).click();
    await settle();
    assert.ok(await comments() > before, 'and a reply: ' + before + ' -> ' + await comments());
    await checkpoint('discussion', {doc: false});
    await dialog.getByRole('button', {name: 'Receive notifications for comments'}).click().catch(() => {});
    await page.keyboard.press('Escape');
    await settle();
    assert.equal(await dialog.count(), 0, 'the modal closes');
    list = await notes();
    same([list[0].title, list[0].description, list[0].tags], ['Renamed note', 'Some details\nan item', ['p', 'ul']], 'the described note');
    await page.waitForTimeout(300);
    await checkpoint('described', {doc: false});

    // The card tool places another in the color chosen for it.
    await page.keyboard.press('Escape');
    await page.locator('[aria-label="Add card"]').first().click();
    await settle();
    await checkpoint('tool-colors', {doc: false});
    await page.mouse.click(500, 400);
    await settle();
    await page.keyboard.type('Second');
    await page.keyboard.press('Escape');
    await settle();
    list = await notes();
    same(list.map(n => n.title), ['Renamed note', 'Second'], 'two notes');
    await checkpoint('two-notes', {doc: false});

    // Duplicating a note makes a copy beside it, deleting removes it, and undo brings it back.
    const center = n => ({x: n.rect.x + n.rect.width / 2, y: n.rect.y + n.rect.height / 2 + 48});
    const renamed = list.find(n => n.title === 'Renamed note');
    await page.keyboard.press('Escape');
    await page.mouse.click(center(renamed).x, center(renamed).y);
    await settle();
    await page.keyboard.press('Control+d');
    await settle();
    list = await notes();
    assert.equal(list.length, 3, 'a copy');
    assert.equal(list.filter(n => n.title === 'Renamed note').length, 2, 'with the same title');
    assert.ok(list.filter(n => n.title === 'Renamed note').every(n => n.description === 'Some details\nan item'), 'and description');
    await page.keyboard.press('Delete');
    await settle();
    list = await notes();
    assert.equal(list.length, 2, 'deleted');
    await page.keyboard.press('Control+z');
    await settle();
    assert.equal((await notes()).length, 3, 'undone');
    await page.keyboard.press('Control+z');
    await settle();
    list = await notes();
    assert.equal(list.length, 2, 'undoing the duplicate too');
    await page.keyboard.press('Escape');
    await page.mouse.move(1300, 900);
    await page.waitForTimeout(400);
    await checkpoint('after-undo', {doc: false});
  }
};
