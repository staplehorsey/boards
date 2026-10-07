import {strict as assert} from 'node:assert';
// With the caret in the mention of an item (a board here), a small menu offers
// to show it as a Workspace link, a Link or its Title; Title makes it plain
// text, Link a link to the item, and the menu goes with the caret.
// Original: editor.ref.plugins.display-as-menu.
export default {
  fixture: 'basic',
  async run({page, settle}) {
    page.on('console', m => { if (m.type() === 'error' && !m.text().includes('contentEditable')) console.log('console:', m.text().slice(0, 400)); });
    await page.locator('[aria-label="Open sidebar"]').first().click().catch(() => {});
    await page.waitForTimeout(800);
    await page.locator('[aria-label="Create new..."]').first().click({force: true});
    await page.waitForTimeout(800);
    await page.getByText('Doc', {exact: true}).first().click();
    await page.waitForTimeout(2000);
    await page.keyboard.type('Refs');
    await page.keyboard.press('Enter');
    await page.keyboard.type('see ');
    await settle();
    // A mention of the other board, put in the text as the search menu would.
    await page.evaluate(() => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow, kw = (n, ns) => c.keyword(ns, n);
      const db = c.deref(flow.app_db);
      const page = $CLJS.page.state.editable(db, c.get(c.first(c.filter(i => c.get_in(i, c.vector(kw('data'), kw('title'))) === 'Refs', $CLJS.items.state.all_items(db))), kw('item-id')));
      const board = c.get(c.first(c.filter(i => c.get_in(i, c.vector(kw('data'), kw('file-type'))) === kw('board', null) || c.name(c.get_in(i, c.vector(kw('data'), kw('file-type'))) || kw('x')) === 'board', $CLJS.items.state.all_items(db))), kw('item-id'));
      const content = c.get_in(page, c.vector(kw('data'), kw('content')));
      const entry = c.first(c.filter(e => c.name(c.get(c.val(e), kw('tag'))) === 'p' && c.count(c.get(c.val(e), kw('content'))) > 0, c.seq(content)));
      const id = c.key(entry);
      const ref = c.vector(kw('ref'), c.hash_map(kw('item-id'), board), 'Untitled board');
      const page2 = c.assoc_in(page, c.vector(kw('data'), kw('content'), id, kw('content')), c.vector('see ', ref));
      c.swap_BANG_(flow.app_db, d => $CLJS.page.state.save(d, page2));
    });
    await settle();
    assert.equal(await page.locator('[data-wc=mention]').count(), 1, 'the mention is there');
    await page.locator('[data-wc=page-viewport] [data-block-id]').nth(1).click();
    await page.keyboard.press('End');
    await page.keyboard.press('ArrowLeft');
    await page.keyboard.press('ArrowLeft');
    await settle();
    const menu = page.locator('[data-wc=display-as-menu]');
    assert.equal(await menu.count(), 1, 'the menu opens with the caret in the mention');
    assert.deepEqual(await menu.locator('[role=option]').allInnerTexts(), ['Workspace link', 'Link', 'Title', 'Embed']);
    await page.keyboard.press('Home');
    await settle();
    assert.equal(await menu.count(), 0, 'and goes with the caret');
    await page.keyboard.press('End');
    await page.keyboard.press('ArrowLeft');
    await settle();
    await menu.locator('[data-kind=title]').dispatchEvent('mousedown');
    await settle();
    assert.equal(await page.locator('[data-wc=mention]').count(), 0, 'no longer a mention');
    assert.ok((await page.locator('[data-wc=page-viewport]').innerText()).includes('see Untitled board'), 'its title is the text');
    assert.equal(await menu.count(), 0);
  }
};
