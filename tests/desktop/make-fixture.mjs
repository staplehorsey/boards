#!/usr/bin/env node
// Builds tests/desktop/fixtures/mixed-board.json by driving the reference app
// (dist/) with real input: one board with a sticky note, a shape, a text, a
// connector between the sticky and the shape, and an uploaded image. Saved
// as the reference's backup shape (the library snapshot and its assets as
// base64), which the round-trip and sample tests seed a library from (the
// app itself no longer imports that format).
//   node tests/desktop/make-fixture.mjs
import {writeFile, mkdir} from 'node:fs/promises';
import path from 'node:path';
import {ROOT, startTargets, launchBrowser, settle, VIEWPORT} from '../../parity/lib/harness.mjs';
import {place, drawWith} from '../../parity/lib/ui.mjs';

// A 2x2 PNG.
const PNG = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAIAAAACCAYAAABytg0kAAAAFklEQVR4AWP4z8DAwMDAxMDAwMAAAA0XAQGq0zJjAAAAAElFTkSuQmCC', 'base64');

const {reference} = await startTargets(['reference']);
const browser = await launchBrowser();
const context = await browser.newContext({viewport: VIEWPORT});
await context.addInitScript(() => {
  let seed = 0x2545f491;
  Math.random = () => { seed ^= seed << 13; seed ^= seed >>> 17; seed ^= seed << 5; return (seed >>> 0) / 4294967296; };
});
const page = await context.newPage();
const done = () => settle(page);
await page.goto(reference.url + '/?parity=1');
await page.waitForFunction(() => window.__parity?.ready());
await done();
await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
await page.locator('[aria-description="Diagram mode"]').click();
await place(page, done, 'Sticky note', 320, 300, 'Round-trip sticky');
await place(page, done, 'Diagram shapes', 800, 300, 'Round-trip shape');
await page.keyboard.press('Escape');
await place(page, done, 'Text', 420, 700, 'Round-trip text');
await drawWith(page, done, 'Connector', [440, 300], [800, 300]);
await page.mouse.click(1200, 900);
await done();
await page.locator('input[id^="upload-image-"]').first().setInputFiles({name: 'red.png', mimeType: 'image/png', buffer: PNG});
await page.waitForTimeout(3000);
await page.mouse.click(1200, 900);
await done();

const document = await page.evaluate(() => window.__parity.document());
const assets = await page.evaluate(() => new Promise((resolve, reject) => {
  const open = indexedDB.open('boards-browser-v1');
  open.onerror = () => reject(open.error);
  open.onsuccess = () => {
    const store = open.result.transaction('assets').objectStore('assets');
    const keys = store.getAllKeys();
    keys.onsuccess = () => {
      const values = store.getAll();
      values.onsuccess = async () => {
        const out = [];
        for (let i = 0; i < keys.result.length; i++) {
          const blob = values.result[i];
          const bytes = new Uint8Array(await blob.arrayBuffer());
          out.push({id: String(keys.result[i]), type: blob.type, data: btoa(String.fromCharCode(...bytes))});
        }
        resolve(out);
      };
    };
  };
}));
const dir = path.join(ROOT, 'tests/desktop/fixtures');
await mkdir(dir, {recursive: true});
await writeFile(path.join(dir, 'mixed-board.json'), JSON.stringify({format: 'boards-backup-v1', document, assets}));
console.log('wrote mixed-board.json:', assets.length, 'assets');
await browser.close();
reference.close();
