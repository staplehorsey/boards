import {strict as assert} from 'node:assert';
// The slash menu's Board, Doc and Folder make an item under the doc whose
// :data :block is {:tag :nest ...}, replace the slash paragraph with it, and
// open it. Back in the doc the item is a nest block: a frame with its title,
// an open link and a button that expands and collapses it.
// Original: the :nest blocks of a page (editor.nest.views).
export default {
  fixture: 'basic',
  async run({page, settle}) {
    page.on('console', m => { if (m.type() === 'error' && !m.text().includes('contentEditable')) console.log('console:', m.text().slice(0, 400)); });
    await page.locator('[aria-label="Open sidebar"]').first().click().catch(() => {});
    await page.waitForTimeout(800);
    const nested = title => page.evaluate(title => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow, kw = (n, ns) => c.keyword(ns, n);
      const db = c.deref(flow.app_db);
      const pages = c.filter(i => c.get_in(i, c.vector(kw('data'), kw('title'))) === title, $CLJS.items.state.all_items(db));
      const id = c.get(c.first(pages), kw('item-id'));
      return c.into_array(c.map(i => JSON.stringify({
        type: c.name(c.get(i, kw('item-type'))),
        mode: c.name(c.get_in(i, c.vector(kw('data'), kw('block'), kw('mode')))),
        order: c.get_in(i, c.vector(kw('data'), kw('order'))) != null}),
        c.filter(i => c.get_in(i, c.vector(kw('data'), kw('block'), kw('tag'))) && !c.get(i, kw('deleted')),
          c.vals(c.get_in(db, c.vector(kw('items'), id, kw('woc'), kw('items'))))))).map(JSON.parse);
    }, title);
    for (const [label, type, mode] of [['Board', 'file', 'embed'], ['Doc', 'file', 'nest'], ['Folder', 'folder', 'nest']]) {
      const title = 'Nests ' + label;
      await page.locator('[aria-label="Create new..."]').first().click({force: true});
      await page.waitForTimeout(800);
      await page.getByText('Doc', {exact: true}).first().click();
      await page.waitForTimeout(2000);
      await page.keyboard.type(title);
      await page.keyboard.press('Enter');
      await page.keyboard.type('/' + label);
      await page.waitForTimeout(400);
      await page.keyboard.press('Enter');
      await page.waitForTimeout(1500);
      await page.locator('[id^=navbar]').getByText(title, {exact: true}).first().click();
      await page.waitForSelector('[data-wc=page-viewport] [data-wc=nest-frame]');
      await settle();
      const items = await nested(title);
      assert.deepEqual(items, [{type, mode, order: false}], `${label}: ${JSON.stringify(items)}`);
      const frame = page.locator('[data-wc=nest-frame]');
      assert.equal(await frame.count(), 1, 'a frame for it');
      assert.equal(await page.locator('[data-wc=page-viewport] [data-block-id]').count() >= 3, true, 'its title, the frame, the paragraph the doc ends with');
      if (label === 'Board') {
        // Taking the block out of the doc sends its item to the Trash (not deleted); undo brings it back.
        const removed = () => page.evaluate(title => {
          const c = $CLJS.cljs.core, flow = $CLJS.uni.flow, kw = (n, ns) => c.keyword(ns, n);
          const db = c.deref(flow.app_db);
          const id = c.get(c.first(c.filter(i => c.get_in(i, c.vector(kw('data'), kw('title'))) === title, $CLJS.items.state.all_items(db))), kw('item-id'));
          const nest = c.first(c.filter(i => c.get_in(i, c.vector(kw('data'), kw('block'), kw('tag'))), c.vals(c.get_in(db, c.vector(kw('items'), id, kw('woc'), kw('items'))))));
          return {removed: c.get_in(nest, c.vector(kw('data'), kw('removed'))) != null, deleted: c.get(nest, kw('deleted')) != null};
        }, title);
        await page.locator('[data-wc=page-viewport] p[data-block-id]').last().click({force: true});
        await page.keyboard.press('Backspace');
        await settle();
        assert.equal(await page.locator('[data-wc=nest-frame]').count(), 0, 'the block is gone');
        assert.deepEqual(await removed(), {removed: true, deleted: false}, 'its board is in the Trash');
        await page.keyboard.press('ControlOrMeta+z');
        await settle();
        assert.equal(await page.locator('[data-wc=nest-frame]').count(), 1, 'undo brings it back');
        assert.deepEqual(await removed(), {removed: false, deleted: false});
      }
      const button = frame.locator('[data-wc=nest-expand-collapse]');
      assert.equal(await button.getAttribute('aria-expanded'), String(mode === 'embed'), `${label} starts ${mode === 'embed' ? 'expanded' : 'collapsed'}`);
      assert.equal(await frame.locator('[data-wc=board-embed-content]').count(), mode === 'embed' ? 1 : 0);
      await button.click();
      await settle();
      assert.equal(await button.getAttribute('aria-expanded'), String(mode !== 'embed'), 'the button toggles it');
      assert.equal(await frame.locator('[data-wc=board-embed-content]').count(), 0);
      // The frame's link opens the item. (The export tour's first card can lie over it: skipped.)
      await page.getByText('Skip tour', {exact: true}).click({timeout: 1000}).catch(() => {});
      await frame.locator('[data-wc=nest-open-item]').click();
      await settle();
      assert.equal(await page.locator('[data-wc=nest-frame]').count(), 0, 'the item is open instead of the doc');
    }
  }
};
