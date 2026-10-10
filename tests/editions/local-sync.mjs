#!/usr/bin/env node
// A local edition signs in to a server and syncs a board with it
// (docs/DISTRIBUTION.md, "Connecting a local edition").
//
// The local app (the development build: target/next, src/html, public) is
// served from its own origin, as a CDN would; the server runs with
// DEV_AUTH=1 (scripts/dev-server.sh) at BOARDS_URL (default
// http://localhost:8099).
//
//   npx shadow-cljs compile app && BOARDS_URL=http://localhost:8931 node tests/editions/local-sync.mjs
import {createServer} from 'node:http';
import {readFile, stat} from 'node:fs/promises';
import path from 'node:path';
import {BASE, assert, email, launchBrowser, step, waitFor} from '../server/lib.mjs';

const ROOT = path.resolve(new URL('../..', import.meta.url).pathname);
const ROOTS = ['target/next', 'src/html', 'public'].map(r => path.join(ROOT, r));
const TYPES = {'.html': 'text/html', '.js': 'text/javascript', '.css': 'text/css', '.json': 'application/json',
  '.svg': 'image/svg+xml', '.png': 'image/png', '.woff2': 'font/woff2'};

async function find(pathname) {
  for (const root of ROOTS) {
    const file = path.join(root, decodeURIComponent(pathname));
    if (file.startsWith(root) && await stat(file).then(s => s.isFile(), () => false)) return file;
  }
  return null;
}

const site = createServer(async (req, res) => {
  const url = new URL(req.url, 'http://x');
  const file = await find(url.pathname) || (path.extname(url.pathname) ? null : path.join(ROOT, 'src/html/index.html'));
  if (!file) { res.writeHead(404).end(); return; }
  res.writeHead(200, {'content-type': TYPES[path.extname(file)] || 'application/octet-stream'});
  res.end(await readFile(file));
});
await new Promise(r => site.listen(0, '127.0.0.1', r));
const LOCAL = `http://127.0.0.1:${site.address().port}`;
const who = email('Syncer');

// The server's side, as that user (DEV_AUTH's x-dev-user header).
async function serverCall(action, params) {
  const res = await fetch(`${BASE}/api/${action}`, {method: 'POST',
    headers: {'content-type': 'application/json', 'x-dev-user': who}, body: JSON.stringify({params})});
  const body = await res.json();
  if (!res.ok) throw new Error(`${action}: ${res.status} ${JSON.stringify(body)}`);
  return body;
}

const browser = await launchBrowser();
let failed = false;
try {
  const ctx = await browser.newContext({viewport: {width: 1300, height: 860}});
  // Signed in on the server already (its own cookie), as after a first visit.
  const login = await ctx.newPage();
  await login.goto(`${BASE}/auth/dev-login?email=${encodeURIComponent(who)}&name=Syncer&next=/`);
  await login.waitForFunction(() => window.__boards?.connected(), null, {timeout: 30000});
  await login.close();

  const page = await ctx.newPage();
  const errors = [];
  page.on('pageerror', e => errors.push(e.message));
  page.on('console', m => { if (m.type() === 'error' || m.type() === 'warning') console.log('console:', m.text().slice(0, 200)); });
  let boardId;

  await step('the local app boots with its own board', async () => {
    await page.goto(LOCAL + '/');
    await page.waitForFunction(() => window.__boardsLocalSync?.selectedId(), null, {timeout: 30000});
    boardId = await page.evaluate(() => window.__boardsLocalSync.selectedId());
    await page.evaluate(id => window.__boardsLocalSync.rename(id, 'Synced plan'), boardId);
    await page.keyboard.press('Escape'); // the tour
  });

  await step('Share says it needs a server', async () => {
    await page.locator('[data-wc="share-button"]').first().click();
    await page.waitForSelector('[data-wc="server-prompt-dialog"]');
    assert.match(await page.locator('[data-wc="server-prompt-dialog"]').textContent(), /needs a Boards server/);
    await page.keyboard.press('Escape');
  });

  await step('the agent\'s sparkle says the agent needs a server, or a key brought to one', async () => {
    await page.locator('[data-wc="agent-button"]').first().click();
    await page.waitForSelector('[data-wc="server-prompt-dialog"]');
    assert.match(await page.locator('[data-wc="server-prompt-dialog"]').textContent(), /AI agents and MCP.*one you bring/);
    await page.keyboard.press('Escape');
  });

  await step('the time machine says history needs a server', async () => {
    await page.locator('[aria-description="Time machine"]').first().click();
    await page.waitForSelector('[data-wc="server-prompt-dialog"]');
    assert.match(await page.locator('[data-wc="server-prompt-dialog"]').textContent(), /History/);
    await page.keyboard.press('Escape');
  });

  await step('signs in to the server through its consent page', async () => {
    await page.evaluate(() => document.dispatchEvent(new KeyboardEvent('keydown', {key: 'Escape'})));
    // The My boards menu → Sync with a server…
    await page.locator('[id^=navbar] a', {hasText: 'My boards'}).first().click({button: 'right'});
    await page.locator('[data-wc="sync-server-menu-item"]').click();
    await page.fill('[data-wc="sync-server-address"]', BASE);
    const popupPromise = page.waitForEvent('popup');
    await page.locator('[data-wc="sync-sign-in"]').click();
    const popup = await popupPromise;
    await popup.waitForSelector('button[value="1"]');
    assert.match(await popup.textContent('main'), new RegExp(LOCAL.replace(/[.:/]/g, '\\$&')));
    await popup.click('button[value="1"]');
    await page.waitForFunction(() => window.__boardsLocalSync.connected(), null, {timeout: 15000});
    await page.waitForSelector('[data-wc="sync-board-list"]');
  });

  await step('picking the board uploads it into the workspace', async () => {
    await page.locator(`[data-item-id="${boardId}"] [data-wc="sync-board-toggle"]`).click();
    await page.waitForFunction(id => window.__boardsLocalSync.links().includes(id), boardId);
    for (let i = 0; i < 5 && process.env.DEBUG_SYNC; i++) {
      await page.waitForTimeout(1000);
      console.log(await page.evaluate(() => JSON.stringify([window.__boardsLocalSync.status(), window.__boardsLocalSync.links()])));
    }
    await page.waitForFunction(() => {
      const s = window.__boardsLocalSync.status();
      return !s['running?'] && (s['last-sync'] || s.error || s['offline?']);
    }, null, {timeout: 15000});
    const status = await page.evaluate(() => window.__boardsLocalSync.status());
    assert.ok(status['last-sync'] && !status.error && !status['offline?'], `synced: ${JSON.stringify(status)}`);
    const board = await serverCall('items.get', {'item-id': boardId});
    assert.equal(board.title, 'Synced plan');
  });

  let workspaceId;
  const noteId = crypto.randomUUID();
  await step("the server's changes come down at once, over the live socket", async () => {
    workspaceId = (await serverCall('items.get', {'item-id': boardId}))['workspace-id'];
    await page.waitForFunction(() => window.__boardsLocalSync.live(), null, {timeout: 10000});
    await serverCall('items.sync', {'workspace-id': workspaceId, since: 0, items: [{
      'item-id': noteId, 'parent-id': boardId, 'item-type': 'object',
      data: JSON.stringify(['^ ', '~:object-type', '~:simple-note', '~:text', 'From the server']), title: '', deleted: false
    }]});
    // No syncNow: the socket's `items` frame starts the round (the timer is 15 s).
    await waitFor(async () => (await page.evaluate(id => window.__boardsLocalSync.children(id), boardId))
      .some(c => c.id === noteId), {message: 'the note to arrive'});
  });

  await step('local edits go up', async () => {
    await page.evaluate(id => window.__boardsLocalSync.rename(id, 'Renamed here'), boardId);
    await page.evaluate(() => window.__boardsLocalSync.syncNow());
    await waitFor(async () => (await serverCall('items.get', {'item-id': boardId})).title === 'Renamed here',
      {message: 'the rename on the server'});
  });

  await step("a board's files go up with it, and the server's come down", async () => {
    const up = crypto.randomUUID();
    await page.evaluate(([id]) => window.__boardsLocalSync.putFile(id, '<svg xmlns="http://www.w3.org/2000/svg"/>', 'image/svg+xml'), [up]);
    const objectId = await page.evaluate(([board, id]) => window.__boardsLocalSync.addObject(board, {'object-type': 'image', src: `/local/assets/${id}`}), [boardId, up]);
    await page.evaluate(() => window.__boardsLocalSync.syncNow());
    await waitFor(async () => (await fetch(`${BASE}/assets/${up}`, {headers: {'x-dev-user': who}})).ok, {message: 'the file on the server'});
    const object = await serverCall('items.get', {'item-id': objectId});
    assert.ok(object.data.includes(`"/assets/${up}"`) && !object.data.includes('/local/'), `the server's copy says /assets/: ${object.data}`);

    // A file added on the server, by its own upload.
    const down = crypto.randomUUID();
    const {parts} = await serverCall('attachment.initiate-upload', {'workspace-id': workspaceId, 'attachment-id': down,
      'content-type': 'text/plain', 'file-name': 'note.txt', 'file-size': 5, 'num-of-parts': 1, 'item-id': boardId});
    assert.ok((await fetch(parts[0].url, {method: 'PUT', body: 'hello'})).ok);
    await serverCall('attachment.complete-upload', {'workspace-id': workspaceId, 'attachment-id': down});
    const fileObject = crypto.randomUUID();
    await serverCall('items.sync', {'workspace-id': workspaceId, since: 0, items: [{
      'item-id': fileObject, 'parent-id': boardId, 'item-type': 'object',
      data: JSON.stringify(['^ ', '~:object-type', '~:image', '~:src', `${BASE}/assets/${down}`]), title: '', deleted: false
    }]});
    await page.evaluate(() => window.__boardsLocalSync.syncNow());
    await waitFor(async () => (await page.evaluate(id => window.__boardsLocalSync.readFile(id), down)) === 'hello',
      {message: 'the file in the library'});
  });

  await step('a tabbed folder syncs with its pages, both ways', async () => {
    // A new local board, wrapped in a tabbed folder by its Add page.
    await page.evaluate(() => document.dispatchEvent(new KeyboardEvent('keydown', {key: 'Escape'})));
    await page.locator('[data-wc=create-new]').first().click();
    await page.getByText('Hit enter to create Board').waitFor();
    await page.keyboard.press('Enter');
    await page.waitForFunction(old => window.__boardsLocalSync.selectedId() !== old, boardId);
    await page.keyboard.press('Escape');
    const board = await page.evaluate(() => window.__boardsLocalSync.selectedId());
    await page.locator('[data-wc=titlebar-overflow]').first().click();
    await page.locator('[data-wc=add-page-submenu]').click();
    await page.locator('[data-wc=add-board-page]').click();
    await page.waitForFunction(() => document.querySelectorAll('[data-wc=multipage-tab]').length === 2);
    await page.keyboard.press('Escape');
    const multipage = await page.evaluate(id => window.__boardsLocalSync.parentId(id), board);
    await page.locator('[id^=navbar] a', {hasText: 'My boards'}).first().click({button: 'right'});
    await page.locator('[data-wc="sync-server-menu-item"]').click();
    await page.locator(`[data-item-id="${multipage}"] [data-wc="sync-board-toggle"]`).click();
    await page.waitForFunction(id => window.__boardsLocalSync.links().includes(id), multipage);
    await page.keyboard.press('Escape');
    await page.evaluate(() => window.__boardsLocalSync.syncNow());
    const pages = async () => (await serverCall('items.list', {'parent-id': multipage})).filter(i => !i.deleted && i['item-type'] === 'file');
    await waitFor(async () => (await serverCall('items.get', {'item-id': multipage}).catch(() => null))?.['item-type'] === 'multipage',
      {message: 'the tabbed folder on the server'});
    await waitFor(async () => (await pages()).length === 2, {message: 'its two pages on the server'});
    // A page renamed on the server comes down.
    const first = (await pages()).find(i => i['item-id'] === board);
    await serverCall('items.sync', {'workspace-id': workspaceId, since: 0, items: [{
      'item-id': board, 'parent-id': multipage, 'item-type': 'file',
      data: first.data.replace(/"~:title","[^"]*"/, '"~:title","From the server"'), title: 'From the server', deleted: false
    }]});
    await page.evaluate(() => window.__boardsLocalSync.syncNow());
    await page.locator('[data-wc=multipage-tab]', {hasText: 'From the server'}).waitFor({timeout: 15000});
  });

  await step('changes in both places keep both', async () => {
    await page.evaluate(id => window.__boardsLocalSync.rename(id, 'Mine'), boardId);
    const board = await serverCall('items.get', {'item-id': boardId});
    await serverCall('items.sync', {'workspace-id': workspaceId, since: 0, items: [{
      'item-id': boardId, 'parent-id': board['parent-id'], 'item-type': 'file',
      data: board.data.replace('Renamed here', 'Theirs'), title: 'Theirs', deleted: false
    }]});
    await page.evaluate(() => window.__boardsLocalSync.syncNow());
    await waitFor(async () => (await page.evaluate(() => window.__boardsLocalSync.conflicts())) === 1, {message: 'a conflict'});
    await waitFor(async () => (await serverCall('items.get', {'item-id': boardId})).title === 'Mine', {message: 'ours on the server'});
  });

  await step('a reload keeps the sign-in and the synced boards', async () => {
    await page.waitForTimeout(800); // the sync state is saved after 300 ms
    await page.reload();
    await page.waitForFunction(() => window.__boardsLocalSync?.connected(), null, {timeout: 30000});
    const links = await page.evaluate(() => window.__boardsLocalSync.links());
    assert.equal(links.length, 2, 'the board and the tabbed folder');
    assert.ok(links.includes(boardId));
    assert.equal(await page.evaluate(() => window.__boardsLocalSync.conflicts()), 1);
    await page.keyboard.press('Escape');
    await page.locator('[id^=navbar] a', {hasText: 'My boards'}).first().click({button: 'right'});
    await page.locator('[data-wc="sync-server-menu-item"]').click();
    await page.waitForSelector('[data-wc="sync-conflict"]');
  });

  await step('sign out revokes the token', async () => {
    await page.locator('[data-wc="sync-sign-out"]').click();
    await page.waitForFunction(() => !window.__boardsLocalSync.connected());
  });

  assert.deepEqual(errors, [], 'no page errors');
  console.log('ok local edition sync');
} catch (e) {
  failed = true;
  console.error('FAILED local edition sync:', e);
} finally {
  await browser.close();
  site.close();
}
process.exit(failed ? 1 : 0);
