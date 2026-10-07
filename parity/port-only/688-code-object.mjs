import {strict as assert} from 'node:assert';
// The Code tool of the shape picker places a code object (780 wide) with a
// click and opens it for typing; its text is a code block, drawn in a box, and
// the bar has the Syntax Highlighting menu that sets its language.
// Original: the :code object type (y1f) and the Code tool (i0g).
export default {
  async run({page, checkpoint, settle}) {
    page.on('console', m => { if (m.type() === 'error') console.log('console:', m.text().slice(0, 300)); });
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.evaluate(() => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow;
      flow.dispatch_sync(c.keyword('board.flowchart.tools.state', 'select-shape-tool'), c.keyword('code'));
    });
    await settle();
    await page.mouse.move(500, 300);
    await page.waitForTimeout(300);
    await page.mouse.click(500, 300);
    await settle();
    await page.keyboard.type('const answer = 42;');
    await settle();
    await checkpoint('typing', {doc: false});
    await page.keyboard.press('Escape');
    await settle();
    const code = (await page.evaluate(() => window.__parity.objects())).find(o => o.type === 'code');
    assert.ok(code, 'a code object was added');
    assert.equal(code.rect.width, 780);
    const text = await page.evaluate(() => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow, kw = n => c.keyword(n);
      const db = c.deref(flow.app_db);
      const board = flow.sub(db, c.keyword('items.state.select', 'item-id'));
      const o = c.first(c.filter(o => c._EQ_(c.get_in(o, c.vector(kw('data'), kw('object-type'))), kw('code')),
                                 c.vals(c.get_in(db, c.vector(kw('items'), board, kw('woc'), kw('items'))))));
      return JSON.stringify(c.clj__GT_js(c.map(b => c.vector(c.get(b, kw('tag')), c.get(b, kw('syntax')), c.get(b, kw('content'))),
                                              c.vals(c.get_in(o, c.vector(kw('data'), kw('content')))))));
    });
    assert.ok(text.includes('code-block') && text.includes('const answer = 42;'), text);
    // Selected, its bar has the language menu.
    await page.mouse.click(520, code.window ? code.window.y + 10 : 310);
    await settle();
    await page.waitForTimeout(300);
    await checkpoint('selected', {doc: false});
  }
};
