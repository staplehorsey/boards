import {strict as assert} from 'node:assert';
import {dispatch} from '../lib/items.mjs';
import {rest} from '../lib/ui.mjs';
// A picture whose file is gone says so over its place on the board: "This
// content is no longer available", or why a copy of it could not be made.
// Original: p$g and o$g (the deleted attachments' layer), nKh (the messages).
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(800, 400);
    const board = await page.evaluate(() => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow;
      return String(flow.sub(c.deref(flow.app_db), c.keyword('items.state.select', 'item-id')));
    });
    const attachment = (id, x, reason) => ({
      'item-id': id, 'parent-id': board, 'item-type': ':object',
      data: {'object-type': ':attachment', rect: {x, y: 200, width: 260, height: 180}, order: [x],
             attachment: {state: ':deleted', 'mime-type': 'image/png', 'file-name': 'gone.png', reason}}
    });
    await dispatch(page, 'board.object.state.upd/update-object', attachment('11111111-1111-4111-8111-111111111111', 300, null));
    await dispatch(page, 'board.object.state.upd/update-object', attachment('22222222-2222-4222-8222-222222222222', 700, ':no-access'));
    await settle();
    await rest(page);
    const texts = await page.evaluate(() => [...document.querySelectorAll('[data-wc="deleted-attachment"]')].map(e => e.textContent));
    assert.deepEqual(texts.sort(), [
      'This content is no longer available',
      'Unable to copy attachment: you do not have access to the original'
    ].sort());
    await checkpoint('deleted', {doc: false});
  }
};
