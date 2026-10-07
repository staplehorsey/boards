import {strict as assert} from 'node:assert';
// A picture whose file will not load shows a faint wash with "Sorry, this image is missing"
// (when it is large enough), instead of nothing. Original: Emh, Ggi.
const pngBuffer = page => page.evaluate(async () => {
  const canvas = document.createElement('canvas');
  canvas.width = 240; canvas.height = 160;
  const g = canvas.getContext('2d');
  g.fillStyle = '#dc2828'; g.fillRect(0, 0, 240, 160);
  const blob = await new Promise(resolve => canvas.toBlob(resolve, 'image/png'));
  return Array.from(new Uint8Array(await blob.arrayBuffer()));
});

export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.waitForTimeout(800);
    const png = Buffer.from(await pngBuffer(page));
    await page.locator('input[id^="upload-image-"]').first().setInputFiles({name: 'gone.png', mimeType: 'image/png', buffer: png});
    await page.waitForTimeout(2500);
    await settle();
    // The thumbnail's address stops answering.
    await page.evaluate(() => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow, kw = n => c.keyword(n);
      const db = c.deref(flow.app_db), id = flow.sub(db, c.keyword('items.state.select', 'item-id'));
      const o = c.first(c.filter(o => c._EQ_(c.get(o, kw('item-type')), kw('object')), c.vals(c.get_in(db, c.vector(kw('items'), id, kw('woc'), kw('items'))))));
      const att = c.assoc_in(c.get_in(o, c.vector(kw('data'), kw('attachment'))), c.vector(kw('metadata'), kw('thumbnail-url')), '/local/assets/00000000-0000-0000-0000-000000000000');
      flow.dispatch(c.keyword('board.attachment.state', 'update-attachment-object'), c.get(o, kw('item-id')), att);
    });
    await page.waitForTimeout(1500);
    await page.keyboard.press('Escape');
    await page.mouse.move(300, 850);
    await page.waitForTimeout(500);
    // The middle of the picture (screen 840, 604): not the red of the file, the faint wash with text.
    const pixel = await page.evaluate(() => {
      const c = [...document.querySelectorAll('canvas')].find(x => x.width > 400);
      const r = c.getBoundingClientRect();
      const g = c.getContext('2d');
      const k = c.width / r.width;
      const d = g.getImageData(Math.round((730 - r.left) * k), Math.round((560 - r.top) * k), 1, 1).data;
      return [d[0], d[1], d[2]];
    }).catch(() => null);
    assert.ok(pixel, 'the canvas can be read');
    assert.ok(!(pixel[0] > 200 && pixel[1] < 80), 'not the red picture: ' + pixel);
    await checkpoint('missing', {doc: false});
  }
};
