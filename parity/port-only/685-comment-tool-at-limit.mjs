import {strict as assert} from 'node:assert';
import {rest} from '../lib/ui.mjs';
// The full toolbar shows the comment tool, after Select and Pan, while the
// plan's object limit is used up: no more objects can be added, comments can.
// Original: HZg with T5 :comment, shown when VB (the object limit reached
// without a free pro plan) holds.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(800, 400);
    await settle();
    assert.equal(await page.locator('[aria-description="Add comment"]').count(), 0, 'no comment tool below the limit');
    const has = await page.evaluate(() => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow, kw = (n, ns) => c.keyword(ns, n);
      const db = c.deref(flow.app_db);
      const ws = flow.sub(db, kw('active-workspace', 'workspace.state.get'));
      return !!ws;
    });
    assert.ok(has, 'the app has an active workspace');
    await page.evaluate(() => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow, kw = (n, ns) => c.keyword(ns, n);
      const ws = flow.sub(c.deref(flow.app_db), kw('active-workspace', 'workspace.state.get'));
      flow.dispatch_sync(kw('set-limits', 'workspace.state.get'), c.get(ws, kw('workspace-id')),
                         c.hash_map(kw('object'), c.hash_map(kw('used'), 100, kw('limit'), 100)));
    });
    await settle();
    await rest(page);
    assert.equal(await page.locator('[aria-description="Add comment"]').count(), 1, 'the comment tool shows at the limit');
    await checkpoint('at-limit', {doc: false});
  }
};
