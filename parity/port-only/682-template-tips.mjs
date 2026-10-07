import {strict as assert} from 'node:assert';
import {tool, rest} from '../lib/ui.mjs';
// Template tips, the admin's template editing mode: on a template board an
// admin marks an object a tip and turns on "Highlight tips", and the canvas
// outlines the tip (orange); on a board made from a template the guidance can
// be deleted in one go, its objects outlined red while the button is hovered.
// Without the feature none of it shows. Original: items.state.tip, the tip
// facet (UYh).
const sub = (page, name, ...args) => page.evaluate(([n, a]) => {
  const c = $CLJS.cljs.core, flow = $CLJS.uni.flow;
  const [ns, nm] = n.split('/');
  const db = c.deref(flow.app_db);
  const board = flow.sub(db, c.keyword('items.state.select', 'item-id'));
  const r = flow.sub.apply(null, [db, c.keyword(ns, nm), ...a.map(x => x === ':board' ? board : x)]);
  return c.clj__GT_js(r);
}, [name, args]);
const update = (page, f) => page.evaluate(f);

export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await tool(page, 'Sticky note');
    await page.mouse.click(900, 500);
    await settle();
    await page.keyboard.type('Start here');
    await page.keyboard.press('Escape');
    await page.keyboard.press('Escape');
    await settle();
    const stickyId = (await page.evaluate(() => window.__parity.objects())).find(o => o.type === 'simple-note').id;

    // Not an admin, not a template: nothing can be set.
    assert.equal(await sub(page, 'items.state.tip/can-set-in-file?', ':board'), false);

    await update(page, () => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow, kw = (n, ns) => c.keyword(ns, n);
      c.swap_BANG_(flow.app_db, db => c.assoc_in(db, c.vector(kw('user'), kw('platform-admin')), true));
      const id = flow.sub(c.deref(flow.app_db), kw('item-id', 'items.state.select'));
      c.apply(flow.dispatch_sync, c.list(kw('update-item', 'items.state.ops'), id,
        item => c.assoc_in(item, c.vector(kw('data'), kw('template?')), true)));
    });
    await settle();
    assert.equal(await sub(page, 'items.state.tip/can-set-in-file?', ':board'), true, 'an admin can set tips on a template');
    assert.equal(Object.keys(await sub(page, 'items.state.tip/tips', ':board')).length, 0);

    await page.evaluate(id => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow, kw = (n, ns) => c.keyword(ns, n);
      const board = flow.sub(c.deref(flow.app_db), kw('item-id', 'items.state.select'));
      flow.dispatch_sync(kw('toggle-tip', 'items.state.tip'), board, $CLJS.cljs.core.uuid(id));
    }, stickyId);
    await settle();
    assert.equal(Object.keys(await sub(page, 'items.state.tip/tips', ':board')).length, 1, 'the sticky is a tip');
    assert.equal(await sub(page, 'items.state.tip/file-highlight-type', ':board'), null, 'not highlighted yet');

    await update(page, () => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow;
      flow.dispatch_sync(c.keyword('items.state.tip', 'toggle-highlight-tips-enabled'));
    });
    await settle();
    await rest(page);
    assert.equal(await sub(page, 'items.state.tip/file-highlight-type', ':board'), 'set');
    await checkpoint('highlighted', {doc: false});

    // A board made from the template: the guidance can all be deleted, and the
    // objects it removes show red while the button is hovered.
    await update(page, () => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow, kw = (n, ns) => c.keyword(ns, n);
      const id = flow.sub(c.deref(flow.app_db), kw('item-id', 'items.state.select'));
      c.apply(flow.dispatch_sync, c.list(kw('update-item', 'items.state.ops'), id,
        item => c.update_in(item, c.vector(kw('data')), d => c.dissoc(d, kw('template?')))));
      flow.dispatch_sync(kw('set-remove-tips-hovered', 'items.state.tip'), true);
    });
    await settle();
    assert.equal(await sub(page, 'items.state.tip/can-remove-all?', ':board'), true);
    assert.equal(await sub(page, 'items.state.tip/file-highlight-type', ':board'), 'remove');
    await rest(page);
    await checkpoint('remove-hovered', {doc: false});

    await update(page, () => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow, kw = (n, ns) => c.keyword(ns, n);
      const board = flow.sub(c.deref(flow.app_db), kw('item-id', 'items.state.select'));
      flow.dispatch_sync(kw('remove-tips', 'items.state.tip'), board);
      flow.dispatch_sync(kw('set-remove-tips-hovered', 'items.state.tip'), false);
    });
    await settle();
    assert.equal(Object.keys(await sub(page, 'items.state.tip/tips', ':board')).length, 0, 'the tips are gone');
    const deleted = await page.evaluate(id => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow, kw = n => c.keyword(n);
      const db = c.deref(flow.app_db);
      const board = flow.sub(db, c.keyword('items.state.select', 'item-id'));
      return !!c.get(c.get_in(db, c.vector(kw('items'), board, kw('woc'), kw('items'), c.uuid(id))), kw('deleted'));
    }, stickyId);
    assert.ok(deleted, 'the tip object was deleted with them');
  }
};
