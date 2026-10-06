// A change that arrives while a fast move (over 100 objects) runs, such as a
// remote edit, is not drawn during the move (the sprites only move) but must
// show once it ends.
//
//   node tests/perf/fast-move-edit.mjs
import assert from 'node:assert/strict';
import {start, openBoard} from './lib.mjs';

const env = await start();
const {page, screen} = await openBoard(env, {notes: 120, columns: 16, zoom: 0.25});
await page.evaluate(() => {
  const ns = $CLJS.board.canvas.facets.objects, orig = ns.draw_object_sprite_BANG_;
  window.__lastDrawn = {};
  ns.draw_object_sprite_BANG_ = function (layer, object) {
    const c = $CLJS.cljs.core;
    window.__lastDrawn[c.str(c.get(object, c.keyword('item-id')))] = c.get_in(object, c.vector(c.keyword('data'), c.keyword('marker')));
    return orig.apply(this, arguments);
  };
});
await page.mouse.click(1300, 900);
await page.keyboard.press('ControlOrMeta+a');
await page.waitForTimeout(500);
const from = await screen(100 + 4 * 260 + 130, 100 + 3 * 260 + 130);
await page.mouse.move(from.x, from.y);
await page.waitForTimeout(300);
await page.mouse.move(from.x + 1, from.y + 1);
await page.waitForTimeout(300);
await page.mouse.down();
for (let i = 1; i <= 5; i++) await page.mouse.move(from.x + i * 5, from.y + i * 3);
const fast = await page.evaluate(() => {
  const c = $CLJS.cljs.core, m = c.get(c.deref($CLJS.uni.flow.app_db), c.keyword('board.object.state.moving', 'fast-move'));
  return m ? c.get(m, c.keyword('fast?')) : null;
});
assert.equal(fast, true, 'the move is a fast one');
// While it runs, one note's content changes.
const id = await page.evaluate(() => {
  const c = $CLJS.cljs.core, kw = (n, ns) => ns ? c.keyword(ns, n) : c.keyword(n);
  const db = c.deref($CLJS.uni.flow.app_db), board = c.get(db, kw('selected-item-id', 'items.state.select'));
  const items = c.get_in(db, c.vector(kw('items'), board, kw('woc'), kw('items')));
  const note = c.first(c.filter(i => c._EQ_(c.get_in(i, c.vector(kw('data'), kw('object-type'))), kw('simple-note')), c.vals(items)));
  $CLJS.uni.flow.dispatch_sync(kw('update-object', 'board.object.state.upd'), c.assoc_in(note, c.vector(kw('data'), kw('marker')), 'edited'));
  return c.str(c.get(note, kw('item-id')));
});
for (let i = 6; i <= 8; i++) await page.mouse.move(from.x + i * 5, from.y + i * 3);
await page.mouse.up();
await page.waitForTimeout(1500);
const drawn = await page.evaluate(id => window.__lastDrawn[id], id);
assert.equal(drawn, 'edited', `the edited note was drawn with its change after the move (last drawn: ${drawn})`);
console.log('ok: a change during a fast move shows after it');
await env.close();
process.exit(0);
