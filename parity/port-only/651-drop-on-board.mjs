// Text and files dropped on the board are added where they were dropped, as a paste would add them.
import assert from 'node:assert/strict';
import {items, objectsOfType} from '../lib/doc.mjs';

export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.waitForTimeout(600);
    const overlay = page.locator('[data-wc="canvas-overlay"]').first();
    // Text.
    const text = await page.evaluateHandle(() => { const d = new DataTransfer(); d.setData('text/plain', 'Dropped words'); return d; });
    await overlay.dispatchEvent('dragover', {dataTransfer: text, clientX: 700, clientY: 400});
    await overlay.dispatchEvent('drop', {dataTransfer: text, clientX: 700, clientY: 400});
    await settle();
    let all = await items(page);
    assert.equal(objectsOfType(all, 'text').length, 1, 'the dropped text is a text object');
    assert.ok(JSON.stringify(objectsOfType(all, 'text')[0].data.content).includes('Dropped words'));
    // A file.
    const file = await page.evaluateHandle(() => {
      const d = new DataTransfer();
      d.items.add(new File([new Uint8Array([1, 2, 3])], 'notes.bin', {type: 'application/octet-stream'}));
      return d;
    });
    await overlay.dispatchEvent('drop', {dataTransfer: file, clientX: 500, clientY: 600});
    await settle();
    await page.waitForTimeout(800);
    all = await items(page);
    assert.equal(objectsOfType(all, 'attachment').length, 1, 'the dropped file is an attachment');
    await checkpoint('dropped');
  }
};
