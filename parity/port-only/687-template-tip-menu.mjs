import {strict as assert} from 'node:assert';
import {tool} from '../lib/ui.mjs';
// The object's context menu has "Set as Template Tip" for an admin editing a
// template: it marks the object a tip, and again unmarks it. Elsewhere the
// item is not there. Original: CIg (qVf).
export default {
  async run({page, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await tool(page, 'Sticky note');
    await page.mouse.click(900, 500);
    await settle();
    await page.keyboard.press('Escape');
    await page.keyboard.press('Escape');
    await settle();
    const tipped = () => page.evaluate(() => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow, kw = n => c.keyword(n);
      const db = c.deref(flow.app_db);
      const board = flow.sub(db, c.keyword('items.state.select', 'item-id'));
      return c.vals(c.get_in(db, c.vector(kw('items'), board, kw('woc'), kw('items')))).constructor && [...c.into_array(c.vals(c.get_in(db, c.vector(kw('items'), board, kw('woc'), kw('items')))))]
        .some(o => c.get_in(o, c.vector(kw('data'), kw('tip?'))) === true);
    });
    const open = async () => {
      await page.mouse.click(900, 500, {button: 'right'});
      await settle();
    };
    await page.mouse.click(900, 500);
    await open();
    assert.equal(await page.getByText('Set as Template Tip').count(), 0, 'not on an ordinary board');
    await page.keyboard.press('Escape');
    await page.evaluate(() => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow, kw = (n, ns) => c.keyword(ns, n);
      c.swap_BANG_(flow.app_db, db => c.assoc_in(db, c.vector(kw('user'), kw('platform-admin')), true));
      const id = flow.sub(c.deref(flow.app_db), kw('item-id', 'items.state.select'));
      c.apply(flow.dispatch_sync, c.list(kw('update-item', 'items.state.ops'), id,
        item => c.assoc_in(item, c.vector(kw('data'), kw('template?')), true)));
    });
    await settle();
    await page.mouse.click(900, 500);
    await open();
    await page.getByText('Set as Template Tip').click();
    await settle();
    assert.equal(await tipped(), true, 'the sticky is a tip');
    await page.mouse.click(900, 500);
    await open();
    await page.getByText('Set as Template Tip').click();
    await settle();
    assert.equal(await tipped(), false, 'and is not any more');
  }
};
