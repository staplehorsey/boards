// The slash menu's Image item opens the file picker; the picked picture comes
// into the doc as an image block (uploaded through the attachment pipeline,
// shown by its thumbnail meanwhile), and the caret goes to the paragraph after.
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import zlib from 'node:zlib';

// A solid w x h picture as a PNG.
function png(w, h, [r, g, b]) {
  const crcTable = Array.from({length: 256}, (_, n) => { let c = n; for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1; return c >>> 0; });
  const crc = buf => { let c = 0xffffffff; for (const x of buf) c = crcTable[(c ^ x) & 255] ^ (c >>> 8); return (c ^ 0xffffffff) >>> 0; };
  const chunk = (type, data) => {
    const len = Buffer.alloc(4); len.writeUInt32BE(data.length);
    const body = Buffer.concat([Buffer.from(type), data]);
    const sum = Buffer.alloc(4); sum.writeUInt32BE(crc(body));
    return Buffer.concat([len, body, sum]);
  };
  const ihdr = Buffer.alloc(13); ihdr.writeUInt32BE(w, 0); ihdr.writeUInt32BE(h, 4); ihdr[8] = 8; ihdr[9] = 2;
  const row = Buffer.concat([Buffer.from([0]), Buffer.from(Array.from({length: w}, () => [r, g, b]).flat())]);
  const raw = Buffer.concat(Array.from({length: h}, () => row));
  return Buffer.concat([Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]), chunk('IHDR', ihdr), chunk('IDAT', zlib.deflateSync(raw)), chunk('IEND', Buffer.alloc(0))]);
}

export default {
  fixture: 'basic',
  async run({page, settle}) {
    const file = path.join(os.tmpdir(), 'slash-image-526.png');
    fs.writeFileSync(file, png(320, 200, [60, 140, 220]));
    await page.locator('[aria-label="Open sidebar"]').first().click().catch(() => {});
    await page.waitForTimeout(800);
    await page.locator('[aria-label="Create new..."]').first().click({force: true});
    await page.waitForTimeout(800);
    await page.getByText('Doc', {exact: true}).first().click();
    await page.waitForTimeout(2000);
    await page.keyboard.type('My title');
    await page.keyboard.press('Enter');
    await page.keyboard.type('Para one');
    await page.keyboard.press('Enter');
    await page.keyboard.type('/imag');
    await settle();
    const chooser = page.waitForEvent('filechooser', {timeout: 8000});
    await page.keyboard.press('Enter');
    (await chooser).setFiles(file);
    await page.waitForTimeout(2500);
    await page.screenshot({path: '/tmp/claude-0/-home-user-boards/3656aad8-90b0-511b-89e7-b0af47888c22/scratchpad/lane-h/po-slash.png'});
    const blocks = await page.evaluate(() => [...document.querySelectorAll('[data-block-id]')].map(b => b.tagName + ':' + (b.querySelector('img') ? 'img' : b.textContent)));
    if (!blocks.some(b => b === 'FIGURE:img')) throw new Error('no image block: ' + JSON.stringify(blocks));
    // The caret went to the paragraph after the picture.
    if (!blocks[blocks.length - 1].startsWith('P:')) throw new Error('no paragraph after the picture: ' + JSON.stringify(blocks));
  }
};
