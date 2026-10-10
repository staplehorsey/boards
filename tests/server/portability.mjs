// .boards files on the server (docs/EDITIONS.md, "Portability"):
// workspace.export of a board and of the whole workspace, workspace.import
// as copies (fresh ids, connector ends and uploads pointing at the copies,
// the uploads themselves copied), arriving live in the open app; the
// Settings → Export & import tab end to end; the MCP export/import tools;
// and importing the desktop's legacy backup fixture.
//
//   node tests/server/portability.mjs     (needs a server: see tests/server/lib.mjs)
import {readFile} from 'node:fs/promises';
import {inflateRawSync} from 'node:zlib';
import path from 'node:path';
import {BASE, assert, login, run, step, waitFor} from './lib.mjs';

const ROOT = path.resolve(new URL('../..', import.meta.url).pathname);
const dialog = page => page.getByRole('dialog', {name: 'Workspace settings'});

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
    const data = bytes.subarray(start, start + size);
    entries[name] = method === 8 ? inflateRawSync(data) : Buffer.from(data);
    p += 46 + nameLength + view.getUint16(p + 30, true) + view.getUint16(p + 32, true);
  }
  return entries;
}

// fetch from the page (with its session); binary bodies go as base64.
const call = (page, url, {json, bytes} = {}) => page.evaluate(async ([url, json, b64]) => {
  const body = json ? JSON.stringify(json) : b64 ? Uint8Array.from(atob(b64), c => c.charCodeAt(0)) : undefined;
  const res = await fetch(url, {method: 'POST', credentials: 'same-origin', body,
    headers: {'content-type': json ? 'application/json' : 'application/octet-stream'}});
  const type = res.headers.get('content-type') || '';
  if (type.includes('json')) return {status: res.status, json: await res.json(), headers: Object.fromEntries(res.headers)};
  const buf = new Uint8Array(await res.arrayBuffer());
  let s = ''; for (const x of buf) s += String.fromCharCode(x);
  return {status: res.status, b64: btoa(s), headers: Object.fromEntries(res.headers)};
}, [url, json, bytes && Buffer.from(bytes).toString('base64')]);

const api = async (page, action, params) => {
  const r = await call(page, `/api/${action}`, {json: {params}});
  assert.equal(r.status, 200, `${action}: ${JSON.stringify(r.json)}`);
  return r.json;
};

const uuid = () => crypto.randomUUID();

await run('.boards export and import', async browser => {
  const {page} = await login(browser, 'Porter');
  const workspace = await page.evaluate(() => window.__boards.workspaceId());
  const {items: start, stag: stag0} = await api(page, 'items.sync', {'workspace-id': workspace, since: 0});
  const section = start.find(i => i['item-type'] === 'section')['item-id'];
  const board = uuid(), sticky = uuid(), image = uuid(), connector = uuid();
  const png = Buffer.from('89504e470d0a1a0a0000000d49484452', 'hex');
  let assetUrl, file;

  await step('a board with a sticky, an uploaded image and a connector', async () => {
    const up = await api(page, 'assets.presign', {'workspace-id': workspace, 'content-type': 'image/png'});
    const put = await page.evaluate(async ([url, b64]) =>
      (await fetch(url, {method: 'PUT', body: Uint8Array.from(atob(b64), c => c.charCodeAt(0))})).status,
    [up['upload-url'], png.toString('base64')]);
    assert.equal(put, 200);
    assetUrl = up.url;
    const t = (...kv) => JSON.stringify(['^ ', ...kv]);
    await api(page, 'items.sync', {'workspace-id': workspace, items: [
      {'item-id': board, 'parent-id': section, 'item-type': 'file', title: 'Port test',
       data: t('~:file-type', '~:board', '~:title', 'Port test', '~:order', 5)},
      {'item-id': sticky, 'parent-id': board, 'item-type': 'object', data: t('~:object-type', '~:simple-note')},
      {'item-id': image, 'parent-id': board, 'item-type': 'object', data: t('~:object-type', '~:image', '~:src', assetUrl)},
      {'item-id': connector, 'parent-id': board, 'item-type': 'object',
       data: t('~:object-type', '~:connector', '~:from', ['^ ', '~:object-id', `~u${sticky}`], '~:to', ['^ ', '~:object-id', `~u${image}`])}]});
  });

  await step('workspace.export of the board answers a .boards zip', async () => {
    const r = await call(page, '/api/workspace.export', {json: {params: {'item-id': board}}});
    assert.equal(r.status, 200, JSON.stringify(r.json));
    assert.equal(r.headers['content-type'], 'application/zip');
    assert.match(r.headers['content-disposition'], /filename="Port test\.boards"/);
    file = Buffer.from(r.b64, 'base64');
    const entries = unzip(file);
    const manifest = JSON.parse(entries['manifest.json']);
    assert.equal(manifest.format, 'boards/1');
    assert.equal(manifest.scope, 'board');
    assert.equal(manifest.items, 4);
    const assetId = assetUrl.split('/').pop();
    assert.deepEqual(manifest.assets.map(a => a.id), [assetId]);
    assert.deepEqual(entries[`assets/${assetId}`], png);
    const lines = entries['items.ndjson'].toString().trim().split('\n').map(l => JSON.parse(l));
    assert.equal(lines[0]['item-id'], board);
    assert.equal(lines[0].title, 'Port test');
    assert.equal(typeof lines[1].data, 'string');
  });

  await step('importing twice makes two copies that arrive live, with their own ids and uploads', async () => {
    for (let i = 0; i < 2; i++) {
      const r = await call(page, `/api/workspace.import?workspace-id=${workspace}`, {bytes: file});
      assert.equal(r.status, 200, JSON.stringify(r.json));
      assert.equal(r.json.items, 4);
      assert.equal(r.json.assets, 1);
      assert.equal(r.json.roots.length, 1);
    }
    await waitFor(() => page.evaluate(() => window.__boards.tree().filter(t => t.title === 'Port test').length === 3),
      {message: 'the copies in the open app'});
    const {items} = await api(page, 'items.sync', {'workspace-id': workspace, since: stag0});
    const copies = items.filter(i => i.title === 'Port test' && i['item-id'] !== board);
    assert.equal(copies.length, 2);
    // Each copy gets a place of its own after its siblings (the client's tree
    // index needs one), not the exported board's.
    const orderOf = item => item.data.match(/"~:order",(\[[^\]]*\])/)?.[1];
    const orders = copies.map(orderOf);
    assert.ok(orders.every(Boolean), 'each copy has a place');
    assert.notEqual(orders[0], orders[1], 'the copies take different places');
    for (const copy of copies) {
      assert.equal(copy['parent-id'], section);
      const kids = items.filter(i => i['parent-id'] === copy['item-id']);
      assert.equal(kids.length, 3);
      const find = type => kids.find(k => k.data.includes(`~:${type}`));
      const conn = find('connector').data;
      assert.ok(conn.includes(`~u${find('simple-note')['item-id']}`), 'connector start points at the copied sticky');
      assert.ok(conn.includes(`~u${find('image')['item-id']}`), 'connector end points at the copied image');
      const src = JSON.parse(find('image').data)[4];
      assert.notEqual(src, assetUrl);
      assert.match(src, new RegExp(`^${BASE}/assets/[0-9a-f-]{36}$`));
      const got = await page.evaluate(async src => [...new Uint8Array(await (await fetch(src)).arrayBuffer())], src);
      assert.deepEqual(Buffer.from(got), png);
    }
  });

  await step('importing into a folder (parent-id alone)', async () => {
    const folder = uuid();
    await api(page, 'items.sync', {'workspace-id': workspace, items: [
      {'item-id': folder, 'parent-id': section, 'item-type': 'folder', title: 'Imports', data: JSON.stringify(['^ ', '~:name', 'Imports'])}]});
    const r = await call(page, `/api/workspace.import?parent-id=${folder}`, {bytes: file});
    assert.equal(r.status, 200, JSON.stringify(r.json));
    assert.equal(r.json['parent-id'], folder);
    const kids = await api(page, 'items.list', {'parent-id': folder});
    assert.deepEqual(kids.map(k => k.title), ['Port test']);
  });

  await step('the desktop legacy backup imports, with its image', async () => {
    const legacy = await readFile(path.join(ROOT, 'tests/desktop/fixtures/mixed-board.json'));
    const r = await call(page, `/api/workspace.import?workspace-id=${workspace}`, {bytes: legacy});
    assert.equal(r.status, 200, JSON.stringify(r.json));
    assert.ok(r.json.items >= 5, JSON.stringify(r.json));
    assert.equal(r.json.assets, JSON.parse(legacy).assets.length);
    const root = r.json.roots[0]['item-id'];
    const kids = await api(page, 'items.list', {'parent-id': root});
    const img = kids.find(k => k.data.includes('~:image'));
    assert.ok(img, 'the image object');
    assert.ok(!img.data.includes('/local/assets/'), 'the image points at the server');
    const src = img.data.match(/https?:\/\/[^"]+\/assets\/[0-9a-f-]{36}/)[0];
    assert.equal(await page.evaluate(async src => (await fetch(src)).status, src), 200);
  });

  await step('bad files are refused with a message', async () => {
    const r = await call(page, `/api/workspace.import?workspace-id=${workspace}`, {bytes: Buffer.from('hello')});
    assert.equal(r.status, 400);
    assert.match(r.json.message, /Not a \.boards file/);
  });

  await step('Settings → Export & import: download the workspace, import it back', async () => {
    await page.getByRole('button', {name: 'Workspace menu'}).click();
    await page.getByRole('menuitem', {name: 'Settings'}).click();
    await dialog(page).getByRole('tab', {name: 'Export & import'}).click();
    const download = page.waitForEvent('download', {timeout: 15000});
    await dialog(page).getByRole('button', {name: 'Export workspace'}).click();
    const d = await download;
    assert.match(d.suggestedFilename(), /\.boards$/);
    const bytes = await readFile(await d.path());
    const manifest = JSON.parse(unzip(bytes)['manifest.json']);
    assert.equal(manifest.scope, 'workspace');
    assert.ok(manifest.items >= 4 * 4, `items: ${manifest.items}`);
    const before = await page.evaluate(() => window.__boards.tree().filter(t => t.title === 'Port test').length);
    await dialog(page).getByLabel('Import a .boards file').setInputFiles({name: 'all.boards', mimeType: 'application/zip', buffer: bytes});
    await dialog(page).getByText('Imported all.boards.').waitFor({timeout: 15000});
    await waitFor(() => page.evaluate(n => window.__boards.tree().filter(t => t.title === 'Port test').length === 2 * n, before),
      {message: 'the imported workspace in the app'});
    await dialog(page).getByRole('button', {name: 'Back to workspace'}).click();
  });

  await step('a doc exports with its blocks and imports as a copy with blocks of its own', async () => {
    const {token} = await api(page, 'account.create-api-token', {name: 'doc porter', 'workspace-id': workspace});
    const mcp = async (name, args) => {
      const res = await fetch(`${BASE}/mcp`, {method: 'POST', headers: {'content-type': 'application/json', authorization: `Bearer ${token}`},
        body: JSON.stringify({jsonrpc: '2.0', id: 1, method: 'tools/call', params: {name, arguments: args}})});
      const body = await res.json();
      assert.ok(!body.result.isError, JSON.stringify(body.result.content));
      return body.result.structuredContent;
    };
    const doc = await mcp('create_doc', {workspace_id: workspace, title: 'Port doc', blocks: ['First paragraph', {tag: 'h2', text: 'Second'}]});
    const r = await call(page, '/api/workspace.export', {json: {params: {'item-id': doc.id}}});
    assert.equal(r.status, 200, JSON.stringify(r.json));
    const entries = unzip(Buffer.from(r.b64, 'base64'));
    const manifest = JSON.parse(entries['manifest.json']);
    assert.equal(manifest.items, 4, 'the doc and its three blocks');
    const lines = entries['items.ndjson'].toString().trim().split('\n').map(l => JSON.parse(l));
    assert.deepEqual(lines.map(l => l['item-type']).sort(), ['block', 'block', 'block', 'file']);
    const imported = await call(page, `/api/workspace.import?workspace-id=${workspace}`, {bytes: Buffer.from(r.b64, 'base64')});
    assert.equal(imported.status, 200, JSON.stringify(imported.json));
    assert.equal(imported.json.items, 4);
    const copy = imported.json.roots[0]['item-id'];
    assert.notEqual(copy, doc.id);
    const copied = await mcp('get_doc', {doc_id: copy});
    assert.equal(copied.title, 'Port doc');
    assert.deepEqual(copied.blocks.map(b => b.text), ['Port doc', 'First paragraph', 'Second', '']);
    const original = await mcp('get_doc', {doc_id: doc.id});
    assert.ok(copied.blocks.slice(1).every(b => !original.blocks.some(o => o.id === b.id)), 'the copy\'s blocks have ids of their own');
  });

  await step('MCP export and import tools', async () => {
    const {token} = await api(page, 'account.create-api-token', {name: 'porter', 'workspace-id': workspace});
    const mcp = async (name, args) => {
      const res = await fetch(`${BASE}/mcp`, {method: 'POST', headers: {'content-type': 'application/json', authorization: `Bearer ${token}`},
        body: JSON.stringify({jsonrpc: '2.0', id: 1, method: 'tools/call', params: {name, arguments: args}})});
      const body = await res.json();
      assert.ok(!body.result.isError, JSON.stringify(body.result.content));
      return body.result.structuredContent;
    };
    const out = await mcp('export', {item_id: board});
    assert.equal(out.file_name, 'Port test.boards');
    assert.equal(out.items, 4);
    const back = await mcp('import', {workspace_id: workspace, file_base64: out.file_base64});
    assert.equal(back.items, 4);
  });
});
