import {strict as assert} from 'node:assert';
// "Show backlinks" in the titlebar of a board lists the docs that mention it,
// and on the doc the same panel sits at the end of the page.
export default {
  fixture: 'basic',
  async run({page, settle}) {
    await page.locator('[aria-label="Open sidebar"]').first().click().catch(() => {});
    await page.waitForTimeout(800);
    await page.locator('[aria-label="Create new..."]').first().click({force: true});
    await page.waitForTimeout(800);
    await page.getByText('Doc', {exact: true}).first().click();
    await page.waitForTimeout(2000);
    await page.keyboard.type('Notes');
    await page.keyboard.press('Enter');
    await page.keyboard.type('see ');
    await settle();
    // A mention of the other board, put in the text as the search menu would.
    await page.evaluate(() => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow, kw = (n, ns) => c.keyword(ns, n);
      const db = c.deref(flow.app_db);
      const all = $CLJS.items.state.all_items(db);
      const docItem = c.first(c.filter(i => c.get_in(i, c.vector(kw('data'), kw('title'))) === 'Notes', all));
      const board = c.first(c.filter(i => c.name(c.get_in(i, c.vector(kw('data'), kw('file-type'))) || kw('x')) === 'board', all));
      const page = $CLJS.page.state.editable(db, c.get(docItem, kw('item-id')));
      const content = c.get_in(page, c.vector(kw('data'), kw('content')));
      const entry = c.first(c.filter(e => c.name(c.get(c.val(e), kw('tag'))) === 'p' && c.count(c.get(c.val(e), kw('content'))) > 0, c.seq(content)));
      const ref = c.vector(kw('ref'), c.hash_map(kw('item-id'), c.get(board, kw('item-id'))), 'Untitled board');
      const page2 = c.assoc_in(page, c.vector(kw('data'), kw('content'), c.key(entry), kw('content')), c.vector('see ', ref));
      c.swap_BANG_(flow.app_db, d => $CLJS.page.state.save(d, page2));
    });
    await settle();
    // The board: its titlebar button shows the docs that mention it.
    await page.locator('[id^=navbar]').getByText('Untitled board', {exact: true}).first().click();
    await page.waitForTimeout(1500);
    await page.locator('[data-wc=backlinks-button]').click();
    await settle();
    const panel = page.locator('[data-wc=backlinks]');
    await panel.waitFor();
    assert.ok((await panel.innerText()).includes('Notes'), 'the doc is listed');
    assert.ok((await panel.innerText()).includes('see Untitled board'), 'with the text around the mention');
    await page.locator('[data-wc=backlinks-button]').click();
    await settle();
    assert.equal(await panel.count(), 0, 'the button hides it');
  }
};
