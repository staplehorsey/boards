import {strict as assert} from 'node:assert';
// A card takes a press in the pan mode (unless the board is presented), as
// the original's clickable-in-pan-mode? says for a task; a click on it opens
// it (Expand task) only where the board is an embed or the screen small, so on
// the desktop a click selects it. Original: $9g and neh for a task.
export default {
  async run({page, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.click(1200, 800);
    await page.keyboard.press('Shift+C');
    await settle();
    await page.keyboard.press('a');
    await settle();
    await page.mouse.click(600, 400);
    await settle();
    await page.keyboard.type('Pan me');
    await page.keyboard.press('Escape');
    await page.keyboard.press('Escape');
    await settle();
    const result = await page.evaluate(() => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow, kw = (n, ns) => c.keyword(ns || null, n);
      const db = c.deref(flow.app_db);
      const board = flow.sub(db, kw('item-id', 'items.state.select'));
      const vk = flow.sub(db, kw('selected-file-viewport-key', 'board.viewport.main.state'));
      const card = c.first(c.filter(o => c._EQ_(c.get_in(o, c.vector(kw('data'), kw('object-type'))), kw('task')),
                                    c.vals(c.get_in(db, c.vector(kw('items'), board, kw('woc'), kw('items'))))));
      const pos = c.hash_map(kw('x'), 0, kw('y'), 0);
      return {
        card: !!card,
        clickable: !!$CLJS.board.canvas.events.clickable_in_pan_mode_QMARK_.call(null, vk, card, pos)
      };
    });
    assert.ok(result.card, 'a card was added');
    assert.ok(result.clickable, 'a card takes a press in the pan mode');
  }
};
