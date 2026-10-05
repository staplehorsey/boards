#!/usr/bin/env node
// The sample board and the first-run tour, in the browser build:
//
//   1. a first visit shows the tour; it steps through and its last step
//      opens the sample board, which imports public/s/samples/sample.boards
//      with every kind of object and its image;
//   2. the tour doesn't come back after a reload, My boards menu → Take the
//      tour shows it again, and a click elsewhere ends it;
//   3. My boards menu → Open the sample board makes another copy;
//   4. an empty My boards page offers the sample;
//   5. parity runs (?parity) never show the tour.
//
//   node tests/desktop/sample.mjs [--root target/next] [--screenshots DIR]
import {readFile, mkdir} from 'node:fs/promises';
import assert from 'node:assert/strict';
import path from 'node:path';
import transit from 'transit-js';
import {ROOT, launchBrowser, VIEWPORT} from '../../parity/lib/harness.mjs';
import {serve} from '../../parity/lib/serve.mjs';

const args = process.argv.slice(2);
const option = (name, fallback) => { const i = args.indexOf('--' + name); return i >= 0 ? args[i + 1] : fallback; };
const root = option('root', 'target/next');
const shots = option('screenshots', null);
if (shots) await mkdir(shots, {recursive: true});
const shot = async (page, name) => { if (shots) await page.screenshot({path: path.join(shots, name + '.png')}); };

const reader = transit.reader('json');
const writer = transit.writer('json');
const types = doc => reader.read(doc.data).map(item => ({
  type: item.get(transit.keyword('item-type')).name(),
  objectType: item.get(transit.keyword('data'))?.get?.(transit.keyword('object-type'))?.name?.(),
  title: item.get(transit.keyword('data'))?.get?.(transit.keyword('title'))
}));

const server = await serve({roots: [root, 'src/html', 'public'].map(r => path.join(ROOT, r))});
const browser = await launchBrowser();
const pages = [];

// The app has drawn (window.__parity exists only in parity runs).
const ready = async page => {
  await page.locator('[aria-description="Create new…"]').first().waitFor({timeout: 30000});
  await page.waitForTimeout(500);
};

async function open(query = '', seed = null) {
  const context = await browser.newContext({viewport: VIEWPORT});
  if (seed) {
    await context.addInitScript(doc => {
      if (!sessionStorage.getItem('seeded')) { localStorage.setItem('boards.document.v1', doc); sessionStorage.setItem('seeded', '1'); }
    }, JSON.stringify(seed));
  }
  const page = await context.newPage();
  page.errors = [];
  page.on('pageerror', e => page.errors.push(e.message));
  pages.push(page);
  await page.goto(server.url + '/' + query);
  await ready(page);
  return page;
}

const libraryDocument = async page => {
  await page.waitForTimeout(700);
  return page.evaluate(() => JSON.parse(localStorage.getItem('boards.document.v1')));
};
const sampleBoards = doc => types(doc).filter(i => i.type === 'file' && i.title === 'Sample board');
const tour = page => page.locator('[data-wc=tour]');
const assetCount = page => page.evaluate(() => new Promise(resolve => {
  const open = indexedDB.open('boards-browser-v1');
  open.onsuccess = () => {
    const keys = open.result.transaction('assets').objectStore('assets').getAllKeys();
    keys.onsuccess = () => resolve(keys.result.length);
  };
}));

// Whether the board's canvas has drawn the sample: counts strongly colored
// pixels (sticky notes, the image) on the largest canvas.
const coloredPixels = page => page.evaluate(() => {
  const canvas = [...document.querySelectorAll('canvas')].sort((a, b) => b.width * b.height - a.width * a.height)[0];
  if (!canvas) return 0;
  const {data} = canvas.getContext('2d').getImageData(0, 0, canvas.width, canvas.height);
  let n = 0;
  for (let i = 0; i < data.length; i += 4 * 7) {
    const max = Math.max(data[i], data[i + 1], data[i + 2]), min = Math.min(data[i], data[i + 1], data[i + 2]);
    if (data[i + 3] > 200 && max - min > 60) n++;
  }
  return n;
});

const results = [];
const check = async (name, fn) => {
  try { await fn(); results.push(['ok', name]); console.log('ok  ', name); }
  catch (e) { results.push(['FAIL', name]); console.log('FAIL', name, '\n     ', (process.env.VERBOSE ? e.message : e.message.split('\n')[0])); }
};

const a = await open();
await check('a first visit shows the tour', async () => {
  await tour(a).waitFor({timeout: 5000});
  assert.match(await tour(a).innerText(), /Add anything from the toolbar/);
  await shot(a, 'tour-1');
});
await check('the tour steps through the board menu and My boards', async () => {
  const seen = [];
  for (let i = 0; i < 6; i++) {
    const text = await tour(a).innerText();
    seen.push(text.split('\n')[0]);
    await shot(a, 'tour-step-' + (i + 1));
    const next = tour(a).getByRole('button', {name: 'Next'});
    if (!await next.count()) break;
    await next.click();
    await tour(a).getByText(`${i + 2} of `).waitFor({timeout: 3000});
  }
  assert.deepEqual(seen, ['Add anything from the toolbar', 'Export a board', 'The My boards menu'], seen.join(' / '));
});
await check('its last step opens the sample board, with every kind of object', async () => {
  await tour(a).getByRole('button', {name: 'Open the sample board'}).click();
  await a.waitForFunction(() => document.querySelector('[aria-description="Click to rename"]')?.textContent.includes('Sample board'), null, {timeout: 15000});
  await a.waitForTimeout(1500);
  await shot(a, 'sample-opened');
  assert.ok(await coloredPixels(a) > 2000, 'the canvas draws the board');
  assert.equal(await tour(a).count(), 0, 'the tour is gone');
  const doc = await libraryDocument(a);
  assert.equal(sampleBoards(doc).length, 1);
  const objectTypes = new Set(types(doc).map(i => i.objectType).filter(Boolean));
  for (const t of ['simple-note', 'shape', 'connector', 'text', 'frame', 'mindmap', 'freehand', 'attachment']) {
    assert.ok(objectTypes.has(t), `has a ${t}: ${[...objectTypes].join(', ')}`);
  }
  assert.ok(await assetCount(a) >= 1, 'the image is stored');
});
await check('the tour stays away after a reload', async () => {
  await a.reload();
  await ready(a);
  await a.waitForTimeout(1500);
  assert.equal(await tour(a).count(), 0);
});
const myBoardsMenu = page => page.locator('[id^=navbar]').getByRole('link', {name: 'My boards', exact: true}).first().click({button: 'right'});
await check('My boards menu → Take the tour shows it again, and a click elsewhere ends it', async () => {
  await myBoardsMenu(a);
  await a.locator('[data-wc=tour-menu-item]').click();
  await tour(a).waitFor({timeout: 3000});
  await a.mouse.click(900, 600);
  await a.waitForTimeout(300);
  assert.equal(await tour(a).count(), 0);
});
await check('My boards menu → Open the sample board makes another copy', async () => {
  await myBoardsMenu(a);
  await a.locator('[data-wc=open-sample-menu-item]').click();
  await a.waitForTimeout(2000);
  assert.equal(sampleBoards(await libraryDocument(a)).length, 2);
});

// An empty library: the structure of the fixture's library, without its board.
const fixture = JSON.parse(await readFile(path.join(ROOT, 'tests/desktop/fixtures/mixed-board.json'), 'utf8')).document;
const structure = reader.read(fixture.data).filter(item => ['workspace', 'section', 'trash'].includes(item.get(transit.keyword('item-type')).name()));
const emptyLibrary = {...fixture, data: writer.write(structure), userData: '[]', selected: '33333333-3333-4333-8333-333333333333'};
const b = await open('', emptyLibrary);
await check('an empty My boards page offers the sample board', async () => {
  const offer = b.locator('[data-wc=open-sample-board]');
  await offer.waitFor({timeout: 5000});
  await shot(b, 'empty-my-boards');
  await offer.click();
  await b.waitForTimeout(2000);
  assert.equal(sampleBoards(await libraryDocument(b)).length, 1);
});

const c = await open('?parity=1');
await check('parity runs never show the tour', async () => {
  await c.waitForTimeout(1500);
  assert.equal(await tour(c).count(), 0);
});
await check('no page errors', async () => {
  assert.deepEqual(pages.flatMap(p => p.errors), []);
});

await browser.close();
server.close();
const failed = results.filter(([s]) => s === 'FAIL').length;
console.log(failed ? `${failed} of ${results.length} checks failed` : `all ${results.length} checks passed`);
process.exit(failed ? 1 : 0);
