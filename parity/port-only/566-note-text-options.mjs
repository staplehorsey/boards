import {strict as assert} from 'node:assert';
// A note's modal edits its description at the user's note text size and
// width: mod - makes the text small and then the column wide, mod = takes
// them back (the text first); the choice is kept in the user's settings under :note.
// Original: board.plan.note.editor.state.text-options (Z2g, $2g) and a3g's theme.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    page.on('console', m => { if (m.type() === 'error') console.log('console:', m.text().slice(0, 400)); });
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.evaluate(() => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow, kw = (n, ns) => c.keyword(ns, n);
      const id = flow.sub(c.deref(flow.app_db), kw('item-id', 'items.state.select'));
      c.apply(flow.dispatch_sync, c.list(kw('update-item', 'items.state.ops'), id,
        item => c.assoc_in(item, c.vector(kw('data'), kw('template?')), true)));
    });
    await settle();
    const same = (actual, expected) => {
      if (JSON.stringify(actual) !== JSON.stringify(expected)) throw new Error(`got ${JSON.stringify(actual)}, wanted ${JSON.stringify(expected)}`);
    };
    const options = () => page.evaluate(() => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow;
      const m = flow.sub(c.deref(flow.app_db), c.keyword('board.plan.note.editor.state.text-options', 'metrics'));
      return c.clj__GT_js(m);
    });
    const dom = () => page.evaluate(() => {
      const el = document.querySelector('[data-wc="note-description"] [id^="editor-"]');
      const cs = el && getComputedStyle(el);
      return el ? {fontSize: cs.getPropertyValue('--page-fs'), width: cs.getPropertyValue('--ideal-text-width')} : null;
    });
    await page.keyboard.press('Shift+C');
    await settle();
    await page.mouse.dblclick(900, 700);
    await settle();
    await page.keyboard.type('A note');
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Control+Enter');
    await settle();
    const dialog = page.getByRole('dialog');
    await dialog.waitFor({timeout: 5000});
    await dialog.locator('[data-wc="note-description"]').click();
    await page.keyboard.type('Some details');
    await settle();

    // By default: the medium text in the normal column.
    same(await options(), {'font-size': 18, 'line-height': 26, 'ideal-text-width': 574});
    same(await dom(), {fontSize: '18px', width: '574px'});
    await checkpoint('medium', {doc: false});

    // mod - : small text; again: the wide column.
    await page.keyboard.press('Control+-');
    await settle();
    same(await options(), {'font-size': 16, 'line-height': 22, 'ideal-text-width': 574});
    same(await dom(), {fontSize: '16px', width: '574px'});
    await page.keyboard.press('Control+-');
    await settle();
    same(await options(), {'font-size': 16, 'line-height': 22, 'ideal-text-width': 916});
    same(await dom(), {fontSize: '16px', width: '916px'});
    await checkpoint('small-wide', {doc: false});

    // mod = : the text goes medium, then the column normal.
    await page.keyboard.press('Control+=');
    await settle();
    same(await options(), {'font-size': 18, 'line-height': 26, 'ideal-text-width': 916});
    await page.keyboard.press('Control+=');
    await settle();
    same(await options(), {'font-size': 18, 'line-height': 26, 'ideal-text-width': 574});

    // The settings are the user's, under :note.
    await page.keyboard.press('Control+-');
    await settle();
    const stored = await page.evaluate(() => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow;
      return c.clj__GT_js(c.get_in(c.deref(flow.app_db), c.vector(c.keyword('user'), c.keyword('data'), c.keyword('note'))));
    });
    same(stored, {'font-scale': 's', 'text-width': 'normal'});
  }
};
