import assert from 'node:assert/strict';
import {decode, diff} from '../lib/png.mjs';
// Restoring a version from the time machine draws what comes back at once:
// a deleted note, a note moved since, and undo and redo of the restore. The
// local app has no log of changes (the time machine says so, as the original's
// local host does), so the log the server would answer is handed to the
// session here, made from the board's own versions; the restore is the
// time machine's own (its Restore button's event).
// Each check compares the canvas with how it looked: before, a note that came
// back with :deleted false was in the store but never drawn.
export default {
  async run({page, settle}) {
    const canvas = async () => {
      await page.mouse.move(700, 845);
      return decode(await page.locator('canvas[data-wc=board-canvas]').first().screenshot());
    };
    // The canvas once two shots in a row are the same.
    const steady = async () => {
      let last = await canvas();
      for (let i = 0; i < 50; i++) {
        await settle();
        const now = await canvas();
        if (diff(now, last, 0).score === 1) return now;
        last = now;
      }
      throw new Error('the canvas never settled');
    };
    const looks = async (expected, label) => {
      let score = 0;
      for (let i = 0; i < 50 && score <= 0.998; i++) {
        score = diff(await canvas(), expected).score;
        if (score <= 0.998) await settle();
      }
      assert.ok(score > 0.998, `${label}: ${(100 * score).toFixed(2)}% of the canvas as expected`);
    };
    // The board's live notes, by text.
    const notes = () => page.evaluate(() => {
      const c = $CLJS.cljs.core, kw = n => c.keyword(n), flow = $CLJS.uni.flow;
      const db = c.deref(flow.app_db);
      const board = flow.sub(db, c.keyword('items.state.select', 'item-id'));
      const items = c.get_in(db, c.vector(kw('items'), board, kw('woc'), kw('items')));
      return c.into_array(c.keep(o => c.get(o, kw('deleted')) == null && c.keyword_identical_QMARK_(c.get(o, kw('item-type')), kw('object'))
        ? c.pr_str(c.get_in(o, c.vector(kw('data'), kw('content')))).match(/"(One|Two|Three)"/)?.[1] ?? '?' : null, c.vals(items))).sort();
    });
    // Keeps each object as it is now, to stand for its version in the log.
    const keep = () => page.evaluate(() => {
      const c = $CLJS.cljs.core, kw = n => c.keyword(n), flow = $CLJS.uni.flow;
      const db = c.deref(flow.app_db);
      const board = flow.sub(db, c.keyword('items.state.select', 'item-id'));
      window.__kept = (window.__kept || []).concat([c.get_in(db, c.vector(kw('items'), board, kw('woc'), kw('items')))]);
    });

    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    for (const [x, text] of [[300, 'One'], [620, 'Two'], [940, 'Three']]) {
      await page.locator('[aria-description="Sticky note"]').first().click();
      await page.mouse.click(x, 300);
      await page.waitForFunction(() => document.activeElement?.isContentEditable);
      await page.keyboard.type(text);
      await page.keyboard.press('Escape');
      await page.keyboard.press('Escape');
      await settle();
    }
    assert.deepEqual(await notes(), ['One', 'Three', 'Two']);
    await keep();
    const before = await steady();

    // Two is deleted and Three moved.
    await page.mouse.click(700, 420);
    await page.keyboard.press('Delete');
    await page.mouse.click(1020, 420);
    for (let i = 0; i < 8; i++) await page.keyboard.press('Shift+ArrowDown');
    await page.keyboard.press('Escape');
    await settle();
    assert.deepEqual(await notes(), ['One', 'Three']);
    await keep();
    const after = await steady();
    assert.ok(diff(after, before).score < 0.99, 'the edits show');

    // The time machine, with the log the server would answer: One, Two and Three
    // made (change 1), Two deleted (2), Three moved (3).
    await page.locator('[aria-description="Time machine"]').click();
    await page.locator('[aria-description="Play"]').waitFor();
    await page.evaluate(() => {
      const c = $CLJS.cljs.core, kw = n => c.keyword(n), flow = $CLJS.uni.flow;
      const [then, now] = window.__kept;
      const pane = c.first(c.keys(c.get(c.deref(flow.app_db), c.keyword('board.history.state', 'sessions'))));
      const entry = (ktag, type, id) => c.hash_map(kw('ktag'), ktag, kw('time'), Date.now() - 1000 * (10 - ktag), kw('type'), kw(type),
        kw('item-id'), id, kw('item'), c.get(type === 'created' ? then : now, id), kw('before'), type === 'created' ? null : c.get(then, id));
      const objs = c.into_array(c.filter(o => c.keyword_identical_QMARK_(c.get(o, kw('item-type')), kw('object')), c.vals(now)));
      const gone = objs.find(o => c.get(o, kw('deleted')) != null);
      const moved = objs.find(o => c.get(o, kw('deleted')) == null && !c._EQ_(o, c.get(then, c.get(o, kw('item-id')))));
      const id = o => c.get(o, kw('item-id'));
      const page = objs.map(o => entry(1, 'created', id(o))).concat([entry(2, 'deleted', id(gone)), entry(3, 'updated', id(moved))]);
      flow.dispatch_sync(c.keyword('board.history.state', 'log-page-loaded'), pane, c.vec(page));
      // Looking at the newest change, then the first.
      flow.dispatch_sync(c.keyword('board.history.state', 'select-change'), pane, 3);
      window.__pane = pane;
    });
    await settle();
    await page.evaluate(() => $CLJS.uni.flow.dispatch_sync($CLJS.cljs.core.keyword('board.history.state', 'select-change'), window.__pane, 1));
    await settle();
    await page.evaluate(() => $CLJS.uni.flow.dispatch_sync($CLJS.cljs.core.keyword('board.history.state', 'restore-snapshot'), window.__pane));
    await page.locator('[aria-description="Play"]').waitFor({state: 'detached'});
    assert.deepEqual(await notes(), ['One', 'Three', 'Two'], 'restored');
    await looks(before, 'restored');

    await page.keyboard.press('ControlOrMeta+z');
    await settle();
    assert.deepEqual(await notes(), ['One', 'Three'], 'undone');
    await looks(after, 'undone');
    await page.keyboard.press('ControlOrMeta+Shift+z');
    await settle();
    assert.deepEqual(await notes(), ['One', 'Three', 'Two'], 'redone');
    await looks(before, 'redone');
  }
};
