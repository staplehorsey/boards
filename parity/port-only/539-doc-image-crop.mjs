import {strict as assert} from 'node:assert';
import zlib from 'node:zlib';
import {items} from '../lib/doc.mjs';
// A picture of a doc: crop it (the rect is kept in the picture's pixels and the
// block shows only that part), open it in the lightbox, give it a caption.
const crcTable = Array.from({length: 256}, (_, n) => { let c = n; for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1; return c >>> 0; });
const crc = buf => { let c = 0xffffffff; for (const b of buf) c = crcTable[(c ^ b) & 0xff] ^ (c >>> 8); return (c ^ 0xffffffff) >>> 0; };
const chunk = (type, data) => {
  const out = Buffer.alloc(12 + data.length);
  out.writeUInt32BE(data.length, 0); out.write(type, 4); data.copy(out, 8);
  out.writeUInt32BE(crc(out.subarray(4, 8 + data.length)), 8 + data.length);
  return out;
};
const png = (w, h) => {
  const raw = Buffer.alloc((w * 4 + 1) * h);
  for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) { const i = y * (w * 4 + 1) + 1 + x * 4; raw[i] = x * 255 / w; raw[i + 1] = y * 255 / h; raw[i + 2] = 180; raw[i + 3] = 255; }
  const head = Buffer.alloc(13); head.writeUInt32BE(w, 0); head.writeUInt32BE(h, 4); head[8] = 8; head[9] = 6;
  return Buffer.concat([Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]), chunk('IHDR', head), chunk('IDAT', zlib.deflateSync(raw)), chunk('IEND', Buffer.alloc(0))]);
};
const imageBlock = async page => (await items(page)).filter(i => i['item-type'] === 'block' && i.data.tag === 'attachment').map(i => i.data)[0];
export default {
  fixture: 'basic',
  async run({page, settle}) {
    await page.locator('[aria-label="Open sidebar"]').first().click().catch(() => {});
    await page.waitForTimeout(800);
    await page.locator('[aria-label="Create new..."]').first().click({force: true});
    await page.waitForTimeout(800);
    await page.getByText('Doc', {exact: true}).first().click();
    await page.waitForTimeout(2000);
    await page.keyboard.type('Pics');
    await page.keyboard.press('Enter');
    await page.evaluate(async b64 => {
      const bytes = Uint8Array.from(atob(b64), c => c.charCodeAt(0));
      await navigator.clipboard.write([new ClipboardItem({'image/png': new Blob([bytes], {type: 'image/png'})})]);
    }, png(600, 300).toString('base64'));
    await page.keyboard.press('ControlOrMeta+v');
    await page.locator('[aria-description="Crop image"]').waitFor();
    await settle();
    assert.equal((await imageBlock(page)).fit, 'text-left', 'a pasted picture sits at the left');
    // Crop: the bottom right corner goes in by 100 x 50.
    await page.locator('[aria-description="Crop image"]').click();
    await settle();
    const crop = await page.locator('[data-wc=image-crop]').boundingBox();
    await page.mouse.move(crop.x + crop.width, crop.y + crop.height);
    await page.mouse.down();
    await page.mouse.move(crop.x + crop.width - 50, crop.y + crop.height - 25, {steps: 5});
    await page.mouse.move(crop.x + crop.width - 100, crop.y + crop.height - 50, {steps: 5});
    await page.mouse.up();
    await page.locator('[aria-description="Done"]').click();
    await settle();
    const cropped = await imageBlock(page);
    assert.ok(cropped['crop-rect'], 'the crop rect is kept');
    assert.ok(Math.abs(cropped['crop-rect'].width - 500) < 4 && Math.abs(cropped['crop-rect'].height - 250) < 4, JSON.stringify(cropped['crop-rect']));
    assert.ok(Math.abs(cropped.width - 500) < 4, 'its width is the cropped width');
    const frame = await page.locator('[data-wc=image-frame]').boundingBox();
    const shown = await page.locator('img[data-wc=image-block]').boundingBox();
    assert.ok(Math.abs(frame.width - 500) < 4 && shown.width > frame.width + 50, `the frame shows part of the picture: ${frame.width} of ${shown.width}`);
    // Resetting the crop puts the whole picture back.
    await page.locator('[aria-description="Crop image"]').click();
    await page.locator('[aria-description="Reset crop"]').click();
    await page.locator('[aria-description="Done"]').click();
    await settle();
    assert.equal((await imageBlock(page))['crop-rect'], undefined, 'no crop');
    // Selected, a click on the picture opens the lightbox; Escape closes it.
    await page.locator('img[data-wc=image-block]').click();
    await page.locator('[data-wc=lightbox]').waitFor();
    await page.keyboard.press('Escape');
    await page.locator('[data-wc=lightbox]').waitFor({state: 'detached'});
    // A caption.
    await page.locator('[aria-description="Add caption"]').click();
    await page.locator('[data-wc=image-caption]').fill('Sunrise');
    await settle();
    const withCaption = (await items(page)).filter(i => i['item-type'] === 'block' && i.data.tag === 'attachment')[0].data;
    assert.equal(withCaption['caption-visible?'], true);
  }
};
