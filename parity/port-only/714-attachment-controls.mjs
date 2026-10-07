import {strict as assert} from 'node:assert';
// The picture and file controls of the context bar: each is one undo step,
// download saves the file under its name, and a PDF opens in the viewer
// (Preview) that Escape closes. Original: board.image.state (toggle-frame,
// reset-scale), board.object.state.rotate, SNg, bhi.
const objects = page => page.evaluate(() => {
  const c = $CLJS.cljs.core, flow = $CLJS.uni.flow, kw = n => c.keyword(n);
  const db = c.deref(flow.app_db), id = flow.sub(db, c.keyword('items.state.select', 'item-id'));
  const items = c.vals(c.get_in(db, c.vector(kw('items'), id, kw('woc'), kw('items'))));
  const live = c.filter(o => c._EQ_(c.get(o, kw('item-type')), kw('object')) && !c.get(o, kw('deleted')), items);
  return c.clj__GT_js(c.mapv(o => c.hash_map(kw('rect'), c.get_in(o, c.vector(kw('data'), kw('rect'))),
                                              kw('angle'), c.get_in(o, c.vector(kw('data'), kw('angle'))),
                                              kw('flip-h'), c.get_in(o, c.vector(kw('data'), kw('flip-h'))),
                                              kw('frame'), c.get_in(o, c.vector(kw('data'), kw('style'), kw('frame'))),
                                              kw('override'), c.get_in(o, c.vector(kw('data'), kw('attachment'), kw('file-name-override')))),
                             live));
});
const pngBuffer = page => page.evaluate(async () => {
  const canvas = document.createElement('canvas');
  canvas.width = 200; canvas.height = 120;
  const g = canvas.getContext('2d');
  g.fillStyle = '#dc2828'; g.fillRect(0, 0, 100, 120);
  g.fillStyle = '#283cdc'; g.fillRect(100, 0, 100, 120);
  const blob = await new Promise(resolve => canvas.toBlob(resolve, 'image/png'));
  return Array.from(new Uint8Array(await blob.arrayBuffer()));
});

export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.waitForTimeout(800);
    const png = Buffer.from(await pngBuffer(page));
    await page.locator('input[id^="upload-image-"]').first().setInputFiles({name: 'halves.png', mimeType: 'image/png', buffer: png});
    await page.waitForTimeout(2000);
    await settle();
    const press = async name => {
      await page.locator(`[aria-description="${name}"]`).first().click();
      await settle();
      await page.mouse.move(300, 850);
      await page.waitForTimeout(400);
    };
    let [o] = await objects(page);
    assert.deepEqual(o.rect, {x: 720, y: 476, width: 200, height: 120});

    await press('Frame');
    [o] = await objects(page);
    assert.equal(o.frame, true);
    assert.deepEqual(o.rect, {x: 712, y: 468, width: 216, height: 136}, 'the frame reaches 8 beyond the picture');
    await page.keyboard.press('Control+z');
    await settle();
    [o] = await objects(page);
    assert.deepEqual(o.rect, {x: 720, y: 476, width: 200, height: 120}, 'undoing the frame');
    assert.ok(!o.frame);

    await press('Flip horizontal');
    [o] = await objects(page);
    assert.equal(o['flip-h'], true);
    await page.keyboard.press('Control+z');
    await settle();
    [o] = await objects(page);
    assert.ok(!(o['flip-h']), 'undoing the flip');

    await press('Rotate');
    [o] = await objects(page);
    assert.equal(o.angle, 90);
    assert.deepEqual([o.rect.width, o.rect.height], [120, 200]);
    // At 100% already: turned, its sides are swapped and still its own size.
    assert.equal(await page.locator('[aria-description="Scale to 100%"]').count(), 0, 'nothing to scale: the button is off');
    await press('Rotate'); await press('Rotate'); await press('Rotate');

    // Make it larger, then scale to 100% brings it back from its top left.
    await page.mouse.move(920, 644);
    await page.mouse.down();
    await page.mouse.move(1000, 700, {steps: 6});
    await page.mouse.up();
    await settle();
    await page.mouse.move(300, 850);
    await page.waitForTimeout(400);
    [o] = await objects(page);
    assert.ok(o.rect.width > 200, 'resized');
    await press('Scale to 100%');
    [o] = await objects(page);
    assert.deepEqual(o.rect, {x: 720, y: 476, width: 200, height: 120});
    await page.keyboard.press('Control+z');
    await settle();
    [o] = await objects(page);
    assert.ok(o.rect.width > 200, 'undoing the scaling');

    // Download saves the file under its name.
    const [download] = await Promise.all([page.waitForEvent('download'), page.locator('[aria-description="Download file"]').first().click()]);
    assert.equal(download.suggestedFilename(), 'halves.png');

    // A PDF: Preview opens the viewer; Escape closes it. Rename edits its card's name.
    await page.keyboard.press('Escape');
    await settle();
    const pdf = '%PDF-1.4\n1 0 obj<</Type/Catalog/Pages 2 0 R>>endobj\ntrailer<</Root 1 0 R>>\n%%EOF';
    await page.locator('input[id^="upload-file-"]').first().setInputFiles({name: 'report.pdf', mimeType: 'application/pdf', buffer: Buffer.from(pdf)});
    await page.waitForTimeout(2000);
    await settle();
    await page.locator('[aria-description="Preview"]').first().click();
    await page.waitForTimeout(800);
    assert.equal(await page.locator('[role=dialog] iframe').count(), 1, 'the viewer is open');
    await page.keyboard.press('Escape');
    await settle();
    assert.equal(await page.locator('[role=dialog] iframe').count(), 0, 'Escape closes it');
    await press('Rename');
    await page.keyboard.type('Final');
    await page.keyboard.press('Enter');
    await settle();
    const all = await objects(page);
    assert.equal(all.find(x => x.override)?.override, 'Final', 'the name the card shows');
    assert.equal(await page.locator('[contenteditable=true]').count(), 0, 'Enter finished the rename');
    await checkpoint('done', {doc: false});
  }
};
