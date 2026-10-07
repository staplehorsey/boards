import zlib from 'node:zlib';
import {rest} from '../lib/ui.mjs';
// A picture pasted into a doc: selecting it gives a bar and resize handles; the
// bar sets how it sits in the text (left, centered, the text's width), its
// caption, and crops it; dragging a handle resizes it.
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
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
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
    await page.waitForTimeout(3000);
    await settle();
    await rest(page);
    await checkpoint('pasted');
    // (It is selected as it is pasted.)
    await page.locator('[aria-description="Center"]').first().click();
    await settle();
    await rest(page);
    await checkpoint('centered');
    await page.locator('[aria-description="Fit to text"]').first().click();
    await settle();
    await rest(page);
    await checkpoint('fit');
    await page.locator('[aria-description="Align left"]').first().click();
    await settle();
    // Resize: the right handle goes 100px left.
    const frame = await page.locator('img[data-wc=image-block]').first().boundingBox();
    await page.mouse.move(frame.x + frame.width, frame.y + frame.height / 2);
    await page.mouse.down();
    await page.mouse.move(frame.x + frame.width - 60, frame.y + frame.height / 2, {steps: 6});
    await page.mouse.move(frame.x + frame.width - 100, frame.y + frame.height / 2, {steps: 6});
    await page.mouse.up();
    await settle();
    await rest(page);
    await checkpoint('resized');
    await page.locator('[aria-description="Add caption"]').first().click();
    await settle();
    await page.keyboard.type('A caption');
    await settle();
    await rest(page);
    await checkpoint('caption');
  }
};
