import assert from 'node:assert/strict';
// Picking the sticky note tool with a click and clicking the board places a
// sticky in text editing; Escape twice, as fast as keys come, leaves editing
// and then the selection, every time, as in the reference. The first Escape
// let go of the editor's focus only on a later tick (the original does it at
// once, Wr), so the second one sometimes reached the editor again and the
// sticky stayed selected. The tool's press is a click, not a drag, also when
// the toolbar notices the pointer only after the press (d3f: the copy under
// the pointer takes no drag from a pointer that didn't move).
export default {
  async run({page, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    const selected = () => page.evaluate(() => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow;
      const vk = flow.sub(c.deref(flow.app_db), c.keyword('board.viewport.main.state', 'selected-file-viewport-key'));
      return c.count(flow.sub(c.deref(flow.app_db), c.keyword('board.selection.state', 'selected-object-ids'), vk) ?? c.PersistentHashSet.EMPTY);
    });
    const count = () => page.evaluate(() => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow, kw = n => c.keyword(n);
      const db = c.deref(flow.app_db);
      const board = flow.sub(db, c.keyword('items.state.select', 'item-id'));
      return c.count(c.get_in(db, c.vector(kw('items'), board, kw('woc'), kw('items'))));
    });
    for (let i = 0; i < 5; i++) {
      const before = await count();
      await page.locator('[aria-description="Sticky note"]').first().click();
      await page.mouse.click(400 + i * 180, 300 + (i % 2) * 300);
      await settle();
      assert.equal(await count(), before + 1, `sticky ${i + 1} is placed`);
      await page.keyboard.press('Escape');
      await page.keyboard.press('Escape');
      await settle();
      assert.equal(await selected(), 0, `two Escapes leave sticky ${i + 1} unselected`);
    }
  }
};
