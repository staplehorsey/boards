#!/usr/bin/env node
// Builds public/s/samples/sample.boards, the "Sample board" offered on an
// empty My boards page and in the help menu: one board with an example of
// every kind of object (sticky notes, shapes, connectors with labels, text
// with headings, lists and checklists, sections, a mind map, freehand
// drawing and an image).
//
// The board is drawn with real input in the reference build (dist/, see
// `npm run build:reference`), then exported from the rewrite (target/next, see
// `npm run next:build`) with its own "Export board…" action, so the shipped
// file is exactly what a person's export would be and opening it goes
// through the same import as any other .boards file.
//
//   node tools/make-sample.mjs [--shots DIR]
import {mkdir, readFile, writeFile} from 'node:fs/promises';
import path from 'node:path';
import {ROOT, startTargets, launchBrowser, settle, VIEWPORT} from '../parity/lib/harness.mjs';
import {serve} from '../parity/lib/serve.mjs';
import {tool, drag} from '../parity/lib/ui.mjs';

const args = process.argv.slice(2);
const shots = args.includes('--shots') ? args[args.indexOf('--shots') + 1] : null;
const OUT = path.join(ROOT, 'public/s/samples/sample.boards');
const TITLE = 'Sample board';

const {reference} = await startTargets(['reference']);
const browser = await launchBrowser();
const context = await browser.newContext({viewport: VIEWPORT, permissions: ['clipboard-read', 'clipboard-write']});
await context.addInitScript(() => {
  let seed = 0x5eed1234;
  Math.random = () => { seed ^= seed << 13; seed ^= seed >>> 17; seed ^= seed << 5; return (seed >>> 0) / 4294967296; };
});
const page = await context.newPage();
const errors = [];
page.on('pageerror', e => errors.push(e.message));
const done = () => settle(page);
const rest = (ms = 400) => page.waitForTimeout(ms);
const shot = async name => { if (shots) await page.screenshot({path: path.join(shots, name + '.png')}); };

await page.goto(reference.url + '/?parity=1');
await page.waitForFunction(() => window.__parity?.ready());
await done();
await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
await done();
await page.locator('[aria-description="Diagram mode"]').click();
await done();

// Rename the board.
await page.locator('[aria-description="Click to rename"]').first().click();
await done();
await page.keyboard.press('ControlOrMeta+a');
await page.keyboard.type(TITLE);
await page.keyboard.press('Enter');
await done();
await page.mouse.click(1420, 980);
await done();

// Coordinates below are board coordinates at 100%. The view is moved with
// the wheel (which pans by exactly its delta), and `at` turns a board point
// into a screen point.
const TOP = 48; // the title bar
let offset = {x: 0, y: 0};
const readOffset = () => page.evaluate(() => {
  const m = window.__parity.document().userData.match(/"~:offset",\["\^ ","~:x",(-?[\d.]+),"~:y",(-?[\d.]+)\]/);
  return m ? {x: Number(m[1]), y: Number(m[2])} : {x: 0, y: 0};
});
const view = async (x, y) => {
  await page.mouse.move(720, 500);
  for (let i = 0; i < 60; i++) {
    await page.waitForTimeout(150);
    offset = await readOffset();
    const dx = x - offset.x, dy = y - offset.y;
    if (Math.abs(dx) < 1 && Math.abs(dy) < 1) break;
    await page.mouse.wheel(Math.max(-200, Math.min(200, dx)), Math.max(-200, Math.min(200, dy)));
  }
  await done();
  await rest(300);
  offset = await readOffset();
  if (Math.abs(offset.x - x) > 1 || Math.abs(offset.y - y) > 1) console.warn('view', {x, y}, 'got', offset);
};
const at = (x, y) => [x - offset.x, y - offset.y + TOP];
const click = async (x, y) => { await page.mouse.click(...at(x, y)); await done(); };
const dragOn = async (from, to, steps) => { await drag(page, at(...from), at(...to), steps); await done(); };
const blank = async () => { await page.mouse.click(1420, 980); await done(); };

// Pasted text lands with its top left corner at the middle of the view.
const paste = async (text, x, y) => {
  const before = offset;
  await view(x - 720, y - 476);
  await page.evaluate(t => navigator.clipboard.writeText(t), text);
  await page.keyboard.press('ControlOrMeta+v');
  await done();
  await rest();
  await blank();
  await view(before.x, before.y);
};

const sticky = async (x, y, text, color) => {
  await page.mouse.move(...at(x, y));
  await tool(page, 'Sticky note');
  await done();
  await click(x, y);
  await page.keyboard.type(text);
  await page.keyboard.press('Escape');
  await done();
  if (color) {
    await rest();
    await page.locator('[data-wc="contextbar"] [aria-label="color"]').first().click();
    await done();
    await page.locator(`[data-wc="contextbar"] [aria-label="${color}"]`).first().click();
    await done();
  }
  await blank();
};

// A shape of the type picked by `key`, placed at its default size.
const shape = async (key, x, y, text) => {
  await page.mouse.move(...at(x, y));
  await page.keyboard.press(key);
  await done();
  await click(x, y);
  await rest(200);
  if (text) await page.keyboard.type(text);
  await page.keyboard.press('Escape');
  await done();
  await blank();
};

const connect = async (from, to, label) => {
  await tool(page, 'Connector');
  await dragOn(from, to);
  await rest();
  if (label) await page.keyboard.type(label);
  await page.keyboard.press('Escape');
  await done();
  await blank();
};

// A section drawn around objects takes them in. Its name sits just above its
// top left corner: clicking it and pressing Enter edits it.
const section = async (from, to, name) => {
  await tool(page, 'Section');
  await dragOn(from, to);
  await rest(500);
  await page.keyboard.press('Escape');
  await done();
  await rest(300);
  await page.keyboard.press('Escape');
  await done();
  await rest(300);
  await click(from[0] + 10, from[1] - 8);
  await page.keyboard.press('Enter');
  await done();
  await page.keyboard.type(name);
  await done();
  await page.keyboard.press('Escape');
  await done();
  await blank();
};

// The layout, in board coordinates (multiples of the 24px grid):
//
//   title
//   [Sticky notes]   [Shapes and connectors]   [Mind map]
//   [Text, lists…]   [Drawing and images]      [Take it anywhere]
const ROW1 = 288, ROW2 = 1008, HEIGHT = 600;
const COL1 = 240, COL2 = 912, COL3 = 1800;

// --- Text (pasted first: a paste lands at the middle of the view, and the
// view can go anywhere while the board is empty) --------------------------
await paste('# Welcome to Boards\nEverything here is a real object: select it, move it, change it. ' +
            'This board is an ordinary .boards file, imported like any other.', COL1 + 24, 96);
await paste('## Text\nText can be **bold**, *italic* or a [link](https://github.com/staplehorsey/boards).\n' +
            '- Bulleted lists\n- with as many items as you like\n' +
            '1. Numbered lists\n2. that count for you\n' +
            '- [x] Checklists\n- [ ] tick items off\n- [ ] right on the board', COL1 + 48, ROW2 + 48);
await paste('## Take it anywhere\nEvery board, folder or whole library saves as one **.boards** file.\n' +
            '- Board menu → **Export board…**\n- My boards menu → **Import boards…**\n' +
            '- The desktop app, a server and a browser all open it\n' +
            '- Importing makes a copy, so you can import twice', COL3 + 48, ROW2 + 48);

// --- Text, lists and checklists ---------------------------------------------
await view(COL1 - 120, ROW2 - 150);
await section([COL1, ROW2], [COL1 + 600, ROW2 + HEIGHT], 'Text, lists and checklists');
await shot('4-text');

// --- Take it anywhere ---------------------------------------------------------
await view(COL3 - 100, ROW2 - 150);
await section([COL3, ROW2], [COL3 + 600, ROW2 + HEIGHT], 'Take it anywhere');
await shot('6-anywhere');

// --- Sticky notes ------------------------------------------------------------
await view(COL1 - 120, 0);
await sticky(COL1 + 48, ROW1 + 48, 'Sticky notes hold short ideas');
await sticky(COL1 + 312, ROW1 + 48, 'Pick a color from the bar above a note', 'Green');
await sticky(COL1 + 48, ROW1 + 312, 'Press N, then click to add one', 'Blue');
await sticky(COL1 + 312, ROW1 + 312, 'Alt + arrow adds a note next to this one', 'Pink');
await section([COL1, ROW1], [COL1 + 600, ROW1 + HEIGHT], 'Sticky notes');
await shot('1-stickies');

// --- Shapes and connectors ---------------------------------------------------
// Shapes are placed by their top left corner at their default sizes: pill
// and rectangle 192 x 96, diamond 192 x 144, oval 144 x 144.
await view(COL2 - 112, 0);
const start = [COL2 + 48, ROW1 + 72], worth = [COL2 + 312, ROW1 + 48];
const ship = [COL2 + 624, ROW1 + 48], rethink = [COL2 + 312, ROW1 + 336];
await shape('u', ...start, 'Start');
await shape('d', ...worth, 'Worth it?');
await shape('o', ...ship, 'Ship it');
await shape('r', ...rethink, 'Rethink');
const center = ([x, y], w, h) => [x + w / 2, y + h / 2];
await connect(center(start, 192, 96), center(worth, 192, 144));
await connect(center(worth, 192, 144), center(ship, 144, 144), 'Yes');
await connect(center(worth, 192, 144), center(rethink, 192, 96), 'No');
await connect(center(rethink, 192, 96), center(start, 192, 96), 'Try again');
await section([COL2, ROW1], [COL2 + 816, ROW1 + HEIGHT], 'Shapes and connectors');
await shot('2-shapes');

// --- Mind map ----------------------------------------------------------------
await view(COL3 - 100, 0);
await tool(page, 'Mind map');
await click(COL3 + 72, ROW1 + 276);
await page.keyboard.type('Plan a trip');
for (const [key, text] of [['Tab', 'Where'], ['ControlOrMeta+Enter', 'When'], ['Tab', 'Spring'],
                           ['Shift+Tab', null], ['ControlOrMeta+Enter', 'Who'], ['ControlOrMeta+Enter', 'Budget']]) {
  await page.keyboard.press(key);
  await done();
  if (text) await page.keyboard.type(text);
}
await page.keyboard.press('Escape');
await done();
await blank();
await section([COL3, ROW1], [COL3 + 600, ROW1 + HEIGHT], 'Mind map');
await shot('3-mindmap');

// --- Drawing and images ------------------------------------------------------
// An image, drawn in the page and uploaded like any picture: it lands with
// its top left corner at the middle of the view.
const png = await page.evaluate(async () => {
  const canvas = document.createElement('canvas');
  canvas.width = 480; canvas.height = 320;
  const g = canvas.getContext('2d');
  const sky = g.createLinearGradient(0, 0, 0, 320);
  sky.addColorStop(0, '#7cc4ff'); sky.addColorStop(1, '#e6f4ff');
  g.fillStyle = sky; g.fillRect(0, 0, 480, 320);
  g.fillStyle = '#ffd34d'; g.beginPath(); g.arc(380, 80, 40, 0, Math.PI * 2); g.fill();
  g.fillStyle = '#4f9d69'; g.beginPath(); g.moveTo(0, 320); g.lineTo(140, 150); g.lineTo(260, 320); g.fill();
  g.fillStyle = '#3b7d53'; g.beginPath(); g.moveTo(160, 320); g.lineTo(320, 120); g.lineTo(480, 320); g.fill();
  const blob = await new Promise(resolve => canvas.toBlob(resolve, 'image/png'));
  return Array.from(new Uint8Array(await blob.arrayBuffer()));
});
await view(COL2 + 288 - 720, ROW2 + 48 - 476);
await page.locator('input[id^="upload-image-"]').first().setInputFiles({name: 'mountains.png', mimeType: 'image/png', buffer: Buffer.from(png)});
await page.waitForTimeout(3000);
await done();
await blank();

await view(COL2 - 112, ROW2 - 150);
await page.keyboard.press('h');
await done();
const stroke = async points => {
  await page.mouse.move(...at(...points[0]));
  await page.mouse.down();
  for (const point of points.slice(1)) await page.mouse.move(...at(...point), {steps: 2});
  await page.mouse.up();
  await done();
};
await stroke(Array.from({length: 31}, (_, i) => [COL2 + 72 + i * 16, ROW2 + 456 + Math.sin(i / 3) * 48]));
await stroke(Array.from({length: 25}, (_, i) => [COL2 + 120 + Math.cos(i / 4) * 72, ROW2 + 168 + Math.sin(i / 4) * 72]));
await page.keyboard.press('Escape');
await done();
await blank();
await section([COL2, ROW2], [COL2 + 816, ROW2 + HEIGHT], 'Drawing and images');
await shot('5-drawing');

await page.keyboard.press('1');
await done();
await rest(800);
await shot('reference');
if (errors.length) console.warn('page errors in the reference build:', errors);

// --- Into the rewrite, and out as a .boards file -----------------------------
await page.waitForTimeout(600);
const document = await page.evaluate(() => window.__parity.document());
const assets = await page.evaluate(() => new Promise((resolve, reject) => {
  const open = indexedDB.open('boards-browser-v1');
  open.onerror = () => reject(open.error);
  open.onsuccess = () => {
    const store = open.result.transaction('assets').objectStore('assets');
    const keys = store.getAllKeys(), values = store.getAll();
    values.onsuccess = async () => {
      const out = [];
      for (let i = 0; i < keys.result.length; i++) {
        out.push({id: String(keys.result[i]), type: values.result[i].type,
                  bytes: Array.from(new Uint8Array(await values.result[i].arrayBuffer()))});
      }
      resolve(out);
    };
  };
}));
await context.close();
reference.close();

const next = await serve({roots: ['target/next', 'src/html', 'public'].map(r => path.join(ROOT, r))});
const nextContext = await browser.newContext({viewport: VIEWPORT, acceptDownloads: true});
await nextContext.addInitScript(doc => {
  if (!sessionStorage.getItem('seeded')) { localStorage.setItem('boards.document.v1', doc); sessionStorage.setItem('seeded', '1'); }
}, JSON.stringify(document));
const port = await nextContext.newPage();
port.on('pageerror', e => errors.push('rewrite: ' + e.message));
await port.goto(next.url + '/?parity=1');
await port.waitForFunction(() => window.__parity?.ready());
await port.evaluate(assets => new Promise((resolve, reject) => {
  const open = indexedDB.open('boards-browser-v1');
  open.onsuccess = () => {
    const tx = open.result.transaction('assets', 'readwrite');
    for (const a of assets) tx.objectStore('assets').put(new Blob([new Uint8Array(a.bytes)], {type: a.type}), a.id);
    tx.oncomplete = resolve;
    tx.onerror = () => reject(tx.error);
  };
}), assets);
await port.locator('[data-wc=titlebar-overflow]').first().click();
const download = port.waitForEvent('download');
await port.getByRole('menuitem', {name: 'Export board…'}).click();
const file = await (await download).path();
await mkdir(path.dirname(OUT), {recursive: true});
await writeFile(OUT, await readFile(file));
if (shots) await port.screenshot({path: path.join(shots, 'rewrite.png')});
console.log(`wrote ${path.relative(ROOT, OUT)} (${(await readFile(OUT)).length} bytes, ${assets.length} assets)`);
if (errors.length) console.warn(errors);
await browser.close();
next.close();
