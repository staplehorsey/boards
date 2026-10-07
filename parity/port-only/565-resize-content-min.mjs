import {strict as assert} from 'node:assert';
import {drawWith, drag, rest} from '../lib/ui.mjs';
// A shape with text, resized from its top left corner to smaller than its
// text needs, stops at the room the text takes and keeps its bottom right
// corner; the text isn't left to overflow.
// Original: the :content-min-fn of the shape's W9e (zUe/cUe) in m7b.
export default {
  async run({page, checkpoint, settle}) {
    page.on('console', m => { if (m.type() === 'error') console.log('console:', m.text().slice(0, 400)); });
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    const shapes = () => page.evaluate(() => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow, kw = (n, ns) => c.keyword(ns, n);
      const db = c.deref(flow.app_db);
      const id = flow.sub(db, kw('item-id', 'items.state.select'));
      return c.into_array(c.map(o => JSON.stringify(c.clj__GT_js(c.get_in(o, c.vector(kw('data'), kw('rect'))))),
        c.filter(o => c._EQ_(c.get_in(o, c.vector(kw('data'), kw('object-type'))), kw('shape')) && !c.get(o, kw('deleted')),
          c.vals(c.get_in(db, c.vector(kw('items'), id, kw('woc'), kw('items'))))))).map(JSON.parse);
    });
    await drawWith(page, settle, 'Diagram shapes', [600, 400], [840, 480]);
    await page.mouse.dblclick(720, 440);
    await settle();
    await page.keyboard.type('Wide wide words');
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(630, 420);
    await settle();
    await rest(page);
    const [before] = await shapes();
    assert.ok(before && before.width >= 200, 'a shape was drawn: ' + JSON.stringify(before));
    await checkpoint('shape', {doc: false});
    // Drag the top left corner past the text.
    const x = before.x, y = before.y + 48;
    await drag(page, [x, y], [x + before.width - 20, y + before.height - 10]);
    await settle();
    await rest(page);
    const [after] = await shapes();
    assert.equal(after.x + after.width, before.x + before.width, 'the right edge stays: ' + JSON.stringify([before, after]));
    assert.equal(after.y + after.height, before.y + before.height, 'the bottom edge stays: ' + JSON.stringify([before, after]));
    assert.ok(after.height > before.height - 10 && after.width >= 16, 'with the room its text needs (more than the 70px asked for): ' + JSON.stringify(after));
    assert.ok(after.width < before.width, 'being narrower: ' + JSON.stringify(after));
    await checkpoint('squeezed', {doc: false});
  }
};
