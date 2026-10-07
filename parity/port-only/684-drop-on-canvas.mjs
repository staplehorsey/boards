import {strict as assert} from 'node:assert';
// What is dropped on the canvas is added to the board where it is dropped:
// a text as if pasted there, files as attachments. Dragging over the canvas
// shows the copy cursor. Original: Ceh, Aeh (the overlay's drag handlers).
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(800, 400);
    const overlay = '[data-wc="canvas-overlay"]';
    const count = async () => (await page.evaluate(() => window.__parity.objects())).filter(o => o.type).length;
    assert.equal(await count(), 0);

    const text = await page.evaluateHandle(() => { const d = new DataTransfer(); d.setData('text/plain', 'Dropped words'); return d; });
    await page.dispatchEvent(overlay, 'dragenter', {dataTransfer: text, clientX: 600, clientY: 400});
    await page.dispatchEvent(overlay, 'dragover', {dataTransfer: text, clientX: 600, clientY: 400});
    await page.dispatchEvent(overlay, 'drop', {dataTransfer: text, clientX: 600, clientY: 400});
    await settle();
    await page.waitForTimeout(500);
    const objects = await page.evaluate(() => window.__parity.objects());
    assert.equal(objects.length, 1, 'the dropped text became an object: ' + JSON.stringify(objects.map(o => o.type)));
    const r = objects[0].rect;
    assert.ok(Math.abs(r.x - 600) < 400 && Math.abs(r.y - 400) < 400, 'near where it was dropped: ' + JSON.stringify(r));
    await checkpoint('dropped', {doc: false});

    // A drop on a board that cannot be edited adds nothing.
    await page.evaluate(() => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow, kw = (n, ns) => c.keyword(ns, n);
      const id = flow.sub(c.deref(flow.app_db), kw('item-id', 'items.state.select'));
      c.apply(flow.dispatch_sync, c.list(kw('update-item', 'items.state.ops'), id, item => c.assoc(item, kw('access'), kw('view'))));
    });
    await settle();
    await page.dispatchEvent(overlay, 'drop', {dataTransfer: text, clientX: 900, clientY: 600});
    await settle();
    await page.waitForTimeout(300);
    assert.equal((await page.evaluate(() => window.__parity.objects())).length, 1, 'nothing was added to a board that can not be edited');
  }
};
