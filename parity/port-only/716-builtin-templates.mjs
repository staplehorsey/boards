import {strict as assert} from 'node:assert';
// The built-in starter templates: each is inserted into a board and draws (every object has its
// drawing and a size, connectors are joined to objects that exist, tables have their rows), has a
// picture for its card and its preview, and the browser lists them all, with the categories they
// belong to; a server that hides them (account.get-user: builtin-templates? false) lists none.
const lib = page => page.evaluate(() => {
  const c = $CLJS.cljs.core, flow = $CLJS.uni.flow, kw = n => c.keyword(n);
  const b = $CLJS.template.builtin;
  return c.clj__GT_js(c.mapv(i => c.hash_map(kw('id'), c.str(c.get(i, kw('item-id'))), kw('key'), c.name(c.get(i, kw('builtin-key'))),
                                             kw('tags'), c.get_in(i, c.vector(kw('data'), kw('tags')))),
                             b.all_items));
});

const board = page => page.evaluate(() => {
  const c = $CLJS.cljs.core, flow = $CLJS.uni.flow, kw = n => c.keyword(n);
  const db = c.deref(flow.app_db), id = flow.sub(db, c.keyword('items.state.select', 'item-id'));
  const items = c.vals(c.get_in(db, c.vector(kw('items'), id, kw('woc'), kw('items'))));
  const live = c.filter(o => !c.get(o, kw('deleted')), items);
  const objs = c.filter(o => c._EQ_(c.get(o, kw('item-type')), kw('object')), live);
  const ids = c.set(c.map(o => c.get(o, kw('item-id')), objs));
  const bad = [];
  c.run_BANG_(o => {
    const d = c.get(o, kw('data')), type = c.name(c.get(d, kw('object-type')));
    const r = c.get(d, kw('rect'));
    if (c.get(d, kw('gfx')) == null && type !== 'group') bad.push(type + ': no drawing');
    if (type !== 'connector' && type !== 'fresh-table' && !(c.get(r, kw('width')) > 0 && c.get(r, kw('height')) > 0)) bad.push(type + ': no size');
    if (type === 'connector') {
      for (const k of ['from-id', 'to-id']) { const v = c.get(d, kw(k)); if (v && !c.contains_QMARK_(ids, v)) bad.push('connector ' + k + ' missing'); }
    }
  }, objs);
  const tables = c.count(c.filter(o => c._EQ_(c.get(c.get(o, kw('data')), kw('object-type')), kw('fresh-table')), objs));
  const rows = c.count(c.filter(o => c._EQ_(c.get(o, kw('item-type')), kw('tb-row')), live));
  return {objects: c.count(objs), bad, tables, rows, id: c.str(id)};
});

export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.waitForTimeout(500);
    // (The harness leaves the set off, to compare with the original: the state turns it on.)
    await page.evaluate(() => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow;
      c.swap_BANG_(flow.app_db, db => c.assoc_in(db, c.vector(c.keyword('user'), c.keyword('builtin-templates?')), true));
    });
    const templates = await lib(page);
    assert.ok(templates.length >= 20 && templates.length <= 40, 'a starter set of ' + templates.length);
    for (const want of ['retro-start-stop-continue', 'brainstorm', 'kanban', 'user-story-map', 'flowchart', 'org-chart', 'mind-map', 'swot',
                        'lean-canvas', 'meeting-notes', 'weekly-planning', 'project-kickoff', 'customer-journey', 'eisenhower', 'matrix-2x2',
                        'roadmap', 'icebreakers']) {
      assert.ok(templates.some(t => t.key === want), 'the set has ' + want);
    }
    const errors = [];
    page.on('pageerror', e => errors.push(e.message));
    let before = (await board(page)).objects;
    const empty = []; const noTags = [];
    for (const t of templates) {
      if (!t.tags?.length) noTags.push(t.key);
      await page.evaluate(id => {
        const c = $CLJS.cljs.core, flow = $CLJS.uni.flow, kw = n => c.keyword(n);
        const db = c.deref(flow.app_db), file = flow.sub(db, c.keyword('items.state.select', 'item-id'));
        flow.dispatch_sync(c.keyword('template.state.importer', 'import-template'), c.hash_map(kw('file-id'), file, kw('template-id'), c.uuid(id)));
      }, t.id);
      await settle();
      await page.waitForTimeout(150);
      const now = await board(page);
      if (now.objects <= before) empty.push(t.key);
      assert.deepEqual(now.bad, [], t.key + ' draws');
      before = now.objects;
    }
    assert.deepEqual(empty, [], 'every template adds objects');
    assert.deepEqual(noTags, [], 'every template has tags');
    const end = await board(page);
    assert.ok(end.tables >= 3 && end.rows >= 6, 'tables came in with their rows');
    assert.deepEqual(errors, [], 'no page errors');

    // A picture for the card and the preview of each.
    const pictures = await page.evaluate(async () => {
      const c = $CLJS.cljs.core, b = $CLJS.template.builtin;
      const missing = [];
      for (const item of c.to_array(b.all_items)) {
        for (const size of ['card', 'preview']) {
          b.refresh_image_BANG_(item, c.keyword(size));
          let url = null;
          for (let i = 0; i < 80 && !url; i++) {
            await new Promise(r => setTimeout(r, 100));
            url = c.get(c.get(c.deref(b.images), c.vector(c.get(item, c.keyword('item-id')), c.keyword(size))), c.keyword('url'));
          }
          if (!url) missing.push(c.name(c.get(item, c.keyword('builtin-key'))) + '/' + size);
        }
      }
      return missing;
    });
    assert.deepEqual(pictures, [], 'every template has its pictures');

    // The browser lists them, in categories; the server's switch hides them.
    await page.keyboard.press('Escape');
    await page.locator('#template-browser-tool').click();
    await page.getByText('All', {exact: true}).first().click();
    await settle();
    await page.waitForTimeout(800);
    const cards = await page.locator('[data-wc=item-card]').count();
    assert.ok(cards >= templates.length, 'the browser lists the set: ' + cards);
    await checkpoint('browser', {doc: false});
    await page.keyboard.press('Escape');
    const hidden = await page.evaluate(() => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow;
      flow.reset_BANG_ ? null : null;
      const db = c.deref(flow.app_db);
      const off = c.assoc_in(db, c.vector(c.keyword('user'), c.keyword('builtin-templates?')), false);
      return c.count(flow.sub(off, c.keyword('template.builtin', 'items')));
    });
    assert.equal(hidden, 0, 'hidden when the server says so');
  }
};
