#!/usr/bin/env node
// Round trip of a board through a .boards file, in the browser build:
//
//   1. library A is seeded with tests/desktop/fixtures/mixed-board.json (a
//      board with a sticky, a shape, a text, a connector and an image made by
//      the reference app; see make-fixture.mjs), and its board is exported
//      from the board's actions menu;
//   2. the file is checked as a zip (manifest, items.ndjson, assets/);
//   3. it's imported twice into an empty library B from the My boards menu,
//      and each copy is compared with the original: same objects and data,
//      fresh ids, connector ends and image uploads pointing at the copies;
//   4. B is reloaded (the copies persist), and the legacy backup itself
//      imports too.
//
//   node tests/desktop/roundtrip.mjs [--root target/next] [--screenshots DIR]
import {readFile, mkdir} from 'node:fs/promises';
import {inflateRawSync} from 'node:zlib';
import assert from 'node:assert/strict';
import path from 'node:path';
import transit from 'transit-js';
import {ROOT, launchBrowser, VIEWPORT} from '../../parity/lib/harness.mjs';
import {serve} from '../../parity/lib/serve.mjs';

const args = process.argv.slice(2);
const option = (name, fallback) => { const i = args.indexOf('--' + name); return i >= 0 ? args[i + 1] : fallback; };
const root = option('root', 'target/next');
const shots = option('screenshots', null);
const FIXTURE = path.join(ROOT, 'tests/desktop/fixtures/mixed-board.json');
const UUID = /[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/gi;

// ---------------------------------------------------------------------------
// Reading documents and zips in Node

const reader = transit.reader('json', {
  mapBuilder: {init: () => ({}), add: (m, k, v) => { m[String(k)] = v; return m; }, finalize: m => m},
  arrayBuilder: {init: () => [], add: (a, v) => { a.push(v); return a; }, finalize: a => a},
  handlers: {DateTime: s => s, Date: s => s, paper: s => ['paper', s], AVLMap: m => m, u: s => s, set: xs => ({'#set': [...xs].map(String).sort()})}
});
const plain = value => {
  if (value === null || value === undefined) return value;
  if (Array.isArray(value)) return value.map(plain);
  if (typeof value === 'object' && value.constructor === Object) return Object.fromEntries(Object.keys(value).sort().map(k => [k, plain(value[k])]));
  if (typeof value === 'object') return String(value); // keywords, uuids
  return value;
};
const readItems = text => reader.read(text).map(plain);

function unzip(bytes) {
  const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
  let end = bytes.length - 22;
  while (end >= 0 && view.getUint32(end, true) !== 0x06054b50) end--;
  assert.ok(end >= 0, 'zip end record');
  const entries = {};
  let p = view.getUint32(end + 16, true);
  for (let i = 0; i < view.getUint16(end + 10, true); i++) {
    assert.equal(view.getUint32(p, true), 0x02014b50, 'central directory record');
    const method = view.getUint16(p + 10, true), size = view.getUint32(p + 20, true);
    const nameLength = view.getUint16(p + 28, true), local = view.getUint32(p + 42, true);
    const name = Buffer.from(bytes.subarray(p + 46, p + 46 + nameLength)).toString('utf8');
    const start = local + 30 + view.getUint16(local + 26, true) + view.getUint16(local + 28, true);
    const data = Buffer.from(bytes.subarray(start, start + size));
    entries[name] = method === 8 ? inflateRawSync(data) : data;
    p += 46 + nameLength + view.getUint16(p + 30, true) + view.getUint16(p + 32, true);
  }
  return entries;
}

// ---------------------------------------------------------------------------
// Driving the app

const server = await serve({roots: [root, 'src/html', 'public'].map(r => path.join(ROOT, r))});
const browser = await launchBrowser();
const fixture = JSON.parse(await readFile(FIXTURE, 'utf8'));

async function openLibrary(seed) {
  const context = await browser.newContext({viewport: VIEWPORT, acceptDownloads: true});
  if (seed) {
    await context.addInitScript(doc => {
      if (!sessionStorage.getItem('seeded')) { localStorage.setItem('boards.document.v1', doc); sessionStorage.setItem('seeded', '1'); }
    }, JSON.stringify(seed));
  }
  const page = await context.newPage();
  const errors = [];
  page.on('pageerror', e => errors.push(e.message));
  page.errors = errors;
  await page.goto(server.url + '/');
  await ready(page);
  return page;
}

async function ready(page) {
  await page.locator('[id^=navbar] [data-wc=item]').first().waitFor({timeout: 30000});
  await page.waitForTimeout(800);
}

const libraryDocument = async page => {
  // Saves are debounced; wait until no save is pending.
  await page.waitForTimeout(600);
  return page.evaluate(() => JSON.parse(localStorage.getItem('boards.document.v1')));
};

const storedAssets = page => page.evaluate(() => new Promise((resolve, reject) => {
  const open = indexedDB.open('boards-browser-v1');
  open.onerror = () => reject(open.error);
  open.onsuccess = () => {
    const store = open.result.transaction('assets').objectStore('assets');
    const keys = store.getAllKeys(), values = store.getAll();
    values.onsuccess = async () => {
      const out = {};
      for (let i = 0; i < keys.result.length; i++) out[keys.result[i]] = Array.from(new Uint8Array(await values.result[i].arrayBuffer()));
      resolve(out);
    };
  };
}));

const putAssets = (page, assets) => page.evaluate(assets => new Promise((resolve, reject) => {
  const open = indexedDB.open('boards-browser-v1');
  open.onsuccess = () => {
    const tx = open.result.transaction('assets', 'readwrite');
    for (const a of assets) tx.objectStore('assets').put(new Blob([Uint8Array.from(atob(a.data), c => c.charCodeAt(0))], {type: a.type}), a.id);
    tx.oncomplete = resolve;
    tx.onerror = () => reject(tx.error);
  };
}), assets);

async function importFile(page, file) {
  const before = (await libraryDocument(page)).data.length;
  await page.locator('[id^=navbar]').getByRole('link', {name: 'My boards', exact: true}).first().click({button: 'right'});
  const chooser = page.waitForEvent('filechooser');
  await page.getByRole('menuitem', {name: 'Import boards…'}).click();
  await (await chooser).setFiles(file);
  await page.waitForFunction(n => (localStorage.getItem('boards.document.v1') || '').length > n + 1000, before, {timeout: 15000});
  await page.waitForTimeout(800);
}

// Boards in a document with their objects, by object type.
function boards(doc) {
  const items = readItems(doc.data);
  return items.filter(i => i[':item-type'] === ':file' && i[':data'][':file-type'] === ':board').map(board => ({
    board,
    taskContainer: items.find(i => i[':parent-id'] === board[':item-id'] && i[':item-type'] === ':task-container'),
    objects: Object.fromEntries(items.filter(i => i[':parent-id'] === board[':item-id'] && i[':item-type'] === ':object')
      .map(i => [i[':data'][':object-type'], i]))
  }));
}

const withoutIds = value => JSON.parse(JSON.stringify(value).replace(UUID, '<id>'));

function compareCopy(original, copy, assetsA, assetsB) {
  assert.equal(copy.board[':data'][':title'], original.board[':data'][':title'], 'board title');
  assert.notEqual(copy.board[':item-id'], original.board[':item-id'], 'board has a fresh id');
  assert.deepEqual(Object.keys(copy.objects).sort(), Object.keys(original.objects).sort(), 'object types');
  for (const [type, object] of Object.entries(original.objects)) {
    const twin = copy.objects[type];
    assert.notEqual(twin[':item-id'], object[':item-id'], `${type} has a fresh id`);
    assert.deepEqual(withoutIds(twin[':data']), withoutIds(object[':data']), `${type} data`);
  }
  // References inside data follow the copies.
  const connector = copy.objects[':connector'][':data'];
  assert.equal(connector[':from-id'], copy.objects[':simple-note'][':item-id'], 'connector starts at the copied sticky');
  assert.equal(connector[':to-id'], copy.objects[':shape'][':item-id'], 'connector ends at the copied shape');
  assert.equal(copy.board[':data'][':task-container-id'], copy.taskContainer?.[':item-id'], 'task container follows');
  // The image's uploads were copied under new ids, with the same bytes.
  const imageA = JSON.stringify(original.objects[':attachment'][':data']);
  const imageB = JSON.stringify(copy.objects[':attachment'][':data']);
  const idsA = [...new Set(imageA.match(UUID))].filter(id => assetsA[id]);
  const idsB = [...new Set(imageB.match(UUID))].filter(id => assetsB[id]);
  assert.equal(idsA.length, 2, 'the original image refers to its upload and thumbnail');
  assert.equal(idsB.length, 2, 'the copied image refers to stored uploads');
  for (const id of idsB) assert.ok(!idsA.includes(id), 'uploads have fresh ids');
  assert.deepEqual(idsB.map(id => assetsB[id]).sort(), idsA.map(id => assetsA[id]).sort(), 'upload bytes');
}

// ---------------------------------------------------------------------------

const results = [];
const check = async (name, fn) => {
  try { await fn(); results.push(['ok', name]); console.log('ok  ', name); }
  catch (e) { results.push(['FAIL', name]); console.log('FAIL', name, '\n     ', e.message); }
};

// 1. Library A: the fixture, exported from the board's actions menu.
const a = await openLibrary(fixture.document);
await putAssets(a, fixture.assets);
const docA = await libraryDocument(a);
const [original] = boards(docA);
const assetsA = await storedAssets(a);
let file, bytes;
await check('export a board from its actions menu', async () => {
  await a.locator('[data-wc=titlebar-overflow]').first().click();
  const download = a.waitForEvent('download');
  await a.getByRole('menuitem', {name: 'Export board…'}).click();
  const d = await download;
  assert.equal(d.suggestedFilename(), 'Untitled board.boards');
  await mkdir(path.join(ROOT, 'tests/desktop/out'), {recursive: true});
  file = path.join(ROOT, 'tests/desktop/out/export.boards');
  await d.saveAs(file);
  bytes = await readFile(file);
});

// 2. The file itself.
await check('the .boards file is a zip with manifest, items and assets', async () => {
  const entries = unzip(bytes);
  const manifest = JSON.parse(entries['manifest.json']);
  assert.equal(manifest.format, 'boards/1');
  assert.equal(manifest.scope, 'board');
  assert.equal(manifest.title, 'Untitled board');
  const lines = entries['items.ndjson'].toString('utf8').trim().split('\n').map(l => JSON.parse(l));
  assert.equal(lines.length, 2 + Object.keys(original.objects).length, 'board, task container and objects');
  assert.equal(manifest.items, lines.length);
  assert.equal(lines[0]['item-id'], original.board[':item-id']);
  assert.equal(lines[0].title, 'Untitled board');
  for (const line of lines) assert.equal(typeof reader.read(line.data), 'object');
  assert.equal(manifest.assets.length, 2);
  for (const {id} of manifest.assets) assert.deepEqual(Array.from(entries['assets/' + id]), assetsA[id], 'asset ' + id);
});

await check('export the whole library from the My boards menu', async () => {
  await a.locator('[id^=navbar]').getByRole('link', {name: 'My boards', exact: true}).first().click({button: 'right'});
  const download = a.waitForEvent('download');
  await a.getByRole('menuitem', {name: 'Export all boards'}).click();
  const d = await download;
  assert.equal(d.suggestedFilename(), 'My boards.boards', 'file name');
  const entries = unzip(await readFile(await d.path()));
  const manifest = JSON.parse(entries['manifest.json']);
  assert.equal(manifest.scope, 'library', 'scope');
  const types = entries['items.ndjson'].toString('utf8').trim().split('\n').map(l => JSON.parse(l)['item-type']);
  assert.ok(!types.some(t => ['workspace', 'section', 'trash'].includes(t)), 'no library structure');
  assert.equal(types.filter(t => t === 'file').length, 1, 'boards: ' + types.join());
});

// 3. Into an empty library, twice.
const b = await openLibrary(null);
await check('import into an empty library makes a copy', async () => {
  await importFile(b, file);
  const copies = boards(await libraryDocument(b)).filter(x => x.objects[':simple-note']);
  assert.equal(copies.length, 1);
  compareCopy(original, copies[0], assetsA, await storedAssets(b));
  if (shots) { await mkdir(shots, {recursive: true}); await b.screenshot({path: path.join(shots, 'imported.png')}); }
});
await check('importing again makes another copy', async () => {
  await importFile(b, file);
  const copies = boards(await libraryDocument(b)).filter(x => x.objects[':simple-note']);
  assert.equal(copies.length, 2);
  const assetsB = await storedAssets(b);
  for (const copy of copies) compareCopy(original, copy, assetsA, assetsB);
  const ids = copies.flatMap(c => [c.board, c.taskContainer, ...Object.values(c.objects)].map(i => i[':item-id']));
  assert.equal(new Set(ids).size, ids.length, 'all ids distinct');
});

// 4. Persistence and the legacy format.
await check('imported boards persist across a reload', async () => {
  await b.waitForTimeout(500);
  await b.reload();
  await ready(b);
  const copies = boards(await libraryDocument(b)).filter(x => x.objects[':simple-note']);
  assert.equal(copies.length, 2);
  assert.ok(await b.locator('[id^=navbar] [data-wc=item]').count() >= 3, 'navbar lists the boards');
});
await check('a legacy boards-backup-v1 file imports as a copy', async () => {
  await importFile(b, FIXTURE);
  const copies = boards(await libraryDocument(b)).filter(x => x.objects[':simple-note']);
  assert.equal(copies.length, 3);
  const assetsB = await storedAssets(b);
  for (const copy of copies) compareCopy(original, copy, assetsA, assetsB);
  if (shots) await b.screenshot({path: path.join(shots, 'legacy-imported.png')});
});
await check('no page errors', async () => {
  assert.deepEqual([...a.errors, ...b.errors], []);
});

await browser.close();
server.close();
const failed = results.filter(([s]) => s === 'FAIL').length;
console.log(failed ? `${failed} of ${results.length} checks failed` : `all ${results.length} checks passed`);
process.exit(failed ? 1 : 0);
