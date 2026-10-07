import {strict as assert} from 'node:assert';
// A doc saved before its blocks were items (all its blocks in the file's
// :content, as the library of an older version has it) opens as it was, and is
// then stored as the original stores a doc: the file with its title, and an
// item for each block. Typing changes that block's item only.
// Original: the :block items of a page (page.model).
export default {
  fixture: 'old-doc',
  async run({page, checkpoint, settle}) {
    page.on('console', m => { if (m.type() === 'error') console.log('console:', m.text().slice(0, 400)); });
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.waitForSelector('[data-wc=page-viewport] [data-block-id]');
    await settle();
    const text = await page.locator('[data-wc=page-viewport]').innerText();
    for (const t of ['Old doc', 'First bold and italic text', 'A heading', 'one'])
      assert.ok(text.includes(t), `the doc shows "${t}": ${text}`);

    const stored = () => page.evaluate(() => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow, kw = (n, ns) => c.keyword(ns, n);
      const db = c.deref(flow.app_db);
      const id = flow.sub(db, kw('item-id', 'items.state.select'));
      const fileItem = $CLJS.items.state.get_item(db, id);
      const blocks = c.vals(c.get_in(db, c.vector(kw('items'), id, kw('woc'), kw('items'))));
      return {
        hasContent: c.contains_QMARK_(c.get(fileItem, kw('data')), kw('content')),
        title: c.get_in(fileItem, c.vector(kw('data'), kw('title'))),
        titleNodes: c.count(c.get_in(fileItem, c.vector(kw('data'), kw('nodes')))),
        blocks: c.into_array(c.map(b => JSON.stringify({
          type: c.name(c.get(b, kw('item-type'))), tag: c.name(c.get_in(b, c.vector(kw('data'), kw('tag')))),
          nodes: c.count(c.get_in(b, c.vector(kw('data'), kw('nodes')))),
          sorted: c.sorted_QMARK_(c.get_in(b, c.vector(kw('data'), kw('nodes'))))}),
          blocks))
      };
    }).then(s => ({...s, blocks: s.blocks.map(JSON.parse)}));

    let s = await stored();
    assert.equal(s.hasContent, false, 'the doc no longer holds its blocks');
    assert.equal(s.title, 'Old doc');
    assert.equal(s.titleNodes, 7, 'its title is a node a character');
    assert.deepEqual(s.blocks.map(b => b.tag).sort(), ['h1', 'p', 'p', 'ul']);
    assert.ok(s.blocks.every(b => b.type === 'block' && b.sorted), JSON.stringify(s.blocks));
    // "First bold and italic text" (26 characters) and the two nodes of each of its two marks.
    assert.equal(s.blocks.find(b => b.tag === 'p' && b.nodes > 0).nodes, 26 + 4);

    // Typing at the end of the bullet changes that block's item.
    await page.locator('[data-wc=page-viewport] li', {hasText: 'one'}).click();
    await page.keyboard.press('End');
    await page.keyboard.type('!');
    await settle();
    s = await stored();
    assert.equal(s.blocks.find(b => b.tag === 'ul').nodes, 4, 'the bullet has one more node');
    assert.equal(s.blocks.find(b => b.tag === 'h1').nodes, 9, 'the heading is as it was');
    await checkpoint('upgraded', {doc: false});
  }
};
