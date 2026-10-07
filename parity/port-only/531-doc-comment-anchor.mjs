import {strict as assert} from 'node:assert';
import {rest} from '../lib/ui.mjs';
// A comment on a doc's text is anchored by a mark of the text (a pair of
// nodes of its block): it is still on its words after the doc is saved and
// opened again, and the thread is still attached to it.
// Original: editor.blockument.comment.state (comment tags), page.model.
export default {
  fixture: 'basic',
  async run({page, settle}) {
    page.on('console', m => { if (m.type() === 'error') console.log('console:', m.text().slice(0, 400)); });
    await page.locator('[aria-label="Open sidebar"]').first().click().catch(() => {});
    await page.waitForTimeout(800);
    await page.locator('[aria-label="Create new..."]').first().click({force: true});
    await page.waitForTimeout(800);
    await page.getByText('Doc', {exact: true}).first().click();
    await page.waitForTimeout(2000);
    await page.keyboard.type('Anchors');
    await page.keyboard.press('Enter');
    await page.keyboard.type('Some words to comment on');
    await settle();
    await page.keyboard.press('Shift+Home');
    await settle();
    await page.keyboard.press('ControlOrMeta+Shift+m');
    await settle();
    await page.keyboard.type('A comment on the words');
    await page.locator('[data-wc="comment-save-button"]').click();
    await settle();
    await rest(page);
    const marked = () => page.locator('[data-wc=page-viewport] [data-comment-tag]').count();
    assert.ok(await marked() > 0, 'the words are marked');
    const stored = () => page.evaluate(() => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow, kw = (n, ns) => c.keyword(ns, n);
      const db = c.deref(flow.app_db);
      const id = flow.sub(db, kw('item-id', 'items.state.select'));
      const blocks = c.vals(c.get_in(db, c.vector(kw('items'), id, kw('woc'), kw('items'))));
      const marks = [];
      for (const b of c.into_array(blocks)) {
        if (c.name(c.get(b, kw('item-type'))) !== 'block') continue;
        for (const t of c.into_array(c.vals(c.get_in(b, c.vector(kw('data'), kw('nodes')))))) {
          if (c.map_QMARK_(t) && c.name(c.get(t, kw('tag'))) === 'comment') marks.push(c.contains_QMARK_(t, kw('close')) ? 'close' : 'open');
        }
      }
      const threads = c.count(c.filter(o => c.name(c.get(o, kw('item-type'))) === 'comment', blocks));
      return {marks, threads};
    });
    let s = await stored();
    assert.deepEqual(s.marks.sort(), ['close', 'open'], 'the mark is a pair of nodes');
    assert.equal(s.threads >= 1, true, 'a thread');
    // Saved and opened again: still on its words, and the thread is its own.
    await page.waitForTimeout(1500);
    await page.reload();
    await page.waitForSelector('[data-wc=page-viewport] [data-block-id]');
    await settle();
    await rest(page);
    assert.ok(await marked() > 0, 'the words are marked after the doc is opened again');
    s = await stored();
    assert.deepEqual(s.marks.sort(), ['close', 'open']);
    await page.locator('[data-wc=page-viewport] [data-comment-tag]').first().click();
    await settle();
    assert.ok(await page.getByText('A comment on the words').count() > 0, 'its thread opens');
  }
};
