import assert from 'node:assert/strict';
// With the time machine open the board is the original's viewer: its own
// objects are not drawn (only the selected change's), nor a tool's placement
// preview; a tool's key and a press add nothing, select all and Delete delete
// nothing, and Enter starts no edit. Closing it shows the board as it was.
export default {
  async run({page, settle}) {
    const probe = () => page.evaluate(() => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow, kw = n => c.keyword(n);
      const db = c.deref(flow.app_db);
      const board = flow.sub(db, c.keyword('items.state.select', 'item-id'));
      const vk = flow.sub(db, c.keyword('board.viewport.main.state', 'selected-file-viewport-key'));
      return {
        count: c.count(c.get_in(db, c.vector(kw('items'), board, kw('woc'), kw('items')))),
        editing: !!c.get(flow.sub(db, c.keyword('board.input.state', 'input')) ?? c.PersistentArrayMap.EMPTY, kw('input-object-id')),
        hidden: flow.sub(db, c.keyword('board.history.state', 'hide-live-objects?'), c.get(vk, kw('pane-id')))
      };
    });
    await page.locator('[aria-description="Sticky note"]').first().click();
    await page.mouse.click(700, 400);
    await settle();
    await page.keyboard.press('Escape');
    await page.keyboard.press('Escape');
    await settle();
    const before = await probe();
    assert.ok(before.count >= 1, 'a sticky to begin with');

    await page.locator('[aria-description="Time machine"]').click();
    await page.locator('[aria-description="Play"]').waitFor();
    await settle();
    assert.equal((await probe()).hidden, true, "the board's own objects give way to the viewer");
    await page.keyboard.press('n');
    await page.mouse.click(900, 500);
    await settle();
    await page.keyboard.press('ControlOrMeta+a');
    await page.keyboard.press('Delete');
    await page.keyboard.press('Enter');
    await settle();
    const during = await probe();
    assert.equal(during.count, before.count, 'nothing added or deleted');
    // (Select all still selects, unseen, as the original's does; 708 compares the events and
    // the pixels, the placement preview's among them, with the reference.)
    assert.equal(during.editing, false, 'no edit started');

    await page.locator('[aria-description="Close"]').last().click();
    await page.locator('[aria-description="Play"]').waitFor({state: 'detached'});
    await settle();
    const after = await probe();
    assert.equal(after.hidden, false, 'the board is back');
    assert.equal(after.count, before.count);
  }
};
