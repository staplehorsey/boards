#!/usr/bin/env node
// End-to-end test of the desktop app: launches Electron (with Playwright's
// Electron driver, from the root package) on a fresh data folder and goes
// through the File and Help menus the way a person does, with the native
// file dialogs answered by the test:
//
//   1. the app opens its library with the first-run tour;
//   2. Help → Open the Sample Board imports the bundled sample;
//   3. File → Export… writes the open board as a .boards file;
//   4. File → Import… reads it back as a copy;
//   5. File → Connect to a Server… opens a server in its own window;
//   6. File → Sync with a Server… signs the library in to a server (its
//      /auth/connect page, in a window the main process watches);
//   7. after a restart the library is still there and the tour isn't.
//
// Needs the client in desktop/app (npm run client) and a display: on Linux
// without one it runs itself under xvfb-run.
//   node test/electron-e2e.mjs [--screenshots DIR]
//   BOARDS_E2E_EXECUTABLE=release/linux-unpacked/boards node test/electron-e2e.mjs
import assert from 'node:assert/strict';
import {mkdtempSync, existsSync, readFileSync} from 'node:fs';
import {mkdir} from 'node:fs/promises';
import http from 'node:http';
import os from 'node:os';
import path from 'node:path';
import {createRequire} from 'node:module';
import {spawnSync} from 'node:child_process';

// Without a display on Linux, run again under a virtual one.
if (process.platform === 'linux' && !process.env.DISPLAY && !process.env.BOARDS_E2E_XVFB) {
  const {status, error} = spawnSync('xvfb-run', ['-a', process.execPath, ...process.argv.slice(1)],
    {stdio: 'inherit', env: {...process.env, BOARDS_E2E_XVFB: '1'}});
  if (error) console.error('No display, and xvfb-run is not available:', error.message);
  process.exit(error ? 1 : status);
}

const DESKTOP = path.resolve(new URL('..', import.meta.url).pathname);
const ROOT = path.resolve(DESKTOP, '..');
const {_electron: electron} = createRequire(path.join(ROOT, 'package.json'))('playwright');
const electronPath = createRequire(path.join(DESKTOP, 'package.json'))('electron');

const args = process.argv.slice(2);
const shots = args.includes('--screenshots') ? args[args.indexOf('--screenshots') + 1] : null;
if (shots) await mkdir(shots, {recursive: true});
if (!process.env.BOARDS_E2E_EXECUTABLE && !existsSync(path.join(DESKTOP, 'app/index.html'))) {
  console.error('desktop/app is missing: run `npm run client` in desktop/ first.');
  process.exit(1);
}

const userData = mkdtempSync(path.join(os.tmpdir(), 'boards-desktop-e2e-'));
const exported = path.join(userData, 'Exported.boards');

// A stand-in Boards server for File → Connect to a Server… and Sync with a
// Server…: its page, /app-config, /auth/connect (which allows at once) and
// account.get-user for the token it hands out.
const server = http.createServer((req, res) => {
  const url = new URL(req.url, 'http://x');
  const cors = {'access-control-allow-origin': '*', 'access-control-allow-headers': 'authorization,content-type,accept'};
  const json = body => { res.writeHead(200, {'content-type': 'application/json', ...cors}); res.end(JSON.stringify(body)); };
  if (req.method === 'OPTIONS') { res.writeHead(204, {...cors, 'access-control-allow-methods': 'GET,POST'}); res.end(); return; }
  if (url.pathname === '/app-config') return json({auth: 'builtin', connect: true, protocol: 1, 'min-client-protocol': 1, version: 'test'});
  if (url.pathname === '/auth/connect') {
    res.writeHead(302, {location: `/auth/connect/done#token=desktop-token&state=${url.searchParams.get('state')}`});
    res.end();
    return;
  }
  if (url.pathname === '/api/account.get-user') {
    if (req.headers.authorization !== 'Bearer desktop-token') { res.writeHead(401, cors); res.end('{}'); return; }
    return json({'user-id': '0f8fad5b-d9cb-469f-a165-70867728950e', email: 'desk@test.dev', name: 'Desk',
                 workspaces: [{'workspace-id': '7c9e6679-7425-40de-944b-e07fc1f90ae7', name: 'Desk', role: 'owner'}]});
  }
  res.writeHead(200, {'content-type': 'text/html'});
  res.end('<!doctype html><title>Stand-in server</title><h1>Boards server</h1>');
});
await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
const serverUrl = `http://127.0.0.1:${server.address().port}`;

// BOARDS_E2E_EXECUTABLE runs a packaged app instead (e.g.
// release/linux-unpacked/boards after `npm run pack`).
const packaged = process.env.BOARDS_E2E_EXECUTABLE;

async function launch() {
  const app = await electron.launch({
    executablePath: packaged || electronPath,
    args: [...(process.getuid?.() === 0 ? ['--no-sandbox'] : []), ...(packaged ? [] : [DESKTOP])],
    env: {...process.env, BOARDS_DESKTOP_USER_DATA: userData}
  });
  const page = await app.firstWindow();
  page.errors = [];
  page.on('pageerror', e => page.errors.push(e.message));
  await page.locator('[aria-description="Create new…"]').first().waitFor({timeout: 30000});
  return {app, page};
}

// Clicks a native menu item by its id (main.cjs, buildMenu).
const menu = (app, id) => app.evaluate(({Menu}, id) => {
  const item = Menu.getApplicationMenu().getMenuItemById(id);
  if (!item) throw new Error('No menu item ' + id);
  item.click();
}, id);

// The next native dialog of `kind` answers `answer`.
const answerDialog = (app, kind, answer) => app.evaluate(({dialog}, [kind, answer]) => {
  const original = dialog[kind];
  dialog[kind] = async () => { dialog[kind] = original; return answer; };
}, [kind, answer]);

const title = page => page.locator('[aria-description="Click to rename"]').first().innerText();
const boardTitles = page => page.locator('[id^=navbar] [data-wc=item]').allInnerTexts();
const shot = async (page, name) => { if (shots) await page.screenshot({path: path.join(shots, name + '.png')}); };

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
  catch (e) { results.push(['FAIL', name]); console.log('FAIL', name, '\n     ', e.message.split('\n').slice(0, 6).join(' | ')); }
};

let {app, page} = await launch();
const errors = [];

await check('the app opens its library from boards://app with the tour', async () => {
  assert.match(page.url(), /^boards:\/\/app\//);
  assert.equal(await page.evaluate(() => typeof window.boardsDesktop?.saveFile), 'function');
  await page.locator('[data-wc=tour]').waitFor({timeout: 10000});
  await shot(page, 'first-run');
  await page.keyboard.press('Escape');
  await page.locator('[data-wc=tour]').waitFor({state: 'detached'});
});

await check('Help → Open the Sample Board imports the bundled sample', async () => {
  await menu(app, 'open-sample');
  await page.waitForFunction(() => document.querySelector('[aria-description="Click to rename"]')?.textContent.includes('Sample board'), null, {timeout: 15000});
  await page.waitForTimeout(1500);
  await shot(page, 'sample');
  assert.ok(await coloredPixels(page) > 2000, 'the canvas draws the board');
  assert.deepEqual((await boardTitles(page)).filter(t => t === 'Sample board').length, 1);
});

await check('File → Export… saves the open board as a .boards file', async () => {
  await answerDialog(app, 'showSaveDialog', {canceled: false, filePath: exported});
  await menu(app, 'export');
  for (let i = 0; i < 50 && !existsSync(exported); i++) await page.waitForTimeout(200);
  const bytes = readFileSync(exported);
  assert.equal(bytes.subarray(0, 2).toString(), 'PK', 'a zip');
  assert.ok(bytes.includes(Buffer.from('manifest.json')) && bytes.includes(Buffer.from('items.ndjson')), 'manifest and items');
  assert.ok(bytes.includes(Buffer.from('assets/')), 'with the image');
});

await check('File → Import… reads a .boards file back as a copy', async () => {
  await answerDialog(app, 'showOpenDialog', {canceled: false, filePaths: [exported]});
  await menu(app, 'import');
  await page.waitForFunction(() => [...document.querySelectorAll('[id^=navbar] [data-wc=item]')].filter(e => e.textContent.trim() === 'Sample board').length === 2, null, {timeout: 15000});
  assert.equal(await title(page), 'Sample board');
});

const tabTitles = page => page.locator('[data-wc=desktop-tab]').allInnerTexts();

await check('tabs: new, close, reopen, duplicate, pin, next and previous, back', async () => {
  await page.locator('[data-wc=desktop-tab-bar]').waitFor();
  assert.equal((await tabTitles(page)).length, 1);
  const first = await title(page);
  await menu(app, 'new-tab');
  await page.waitForFunction(() => document.querySelectorAll('[data-wc=desktop-tab]').length === 2);
  assert.match(await page.locator('[data-wc=desktop-tab][aria-selected=true]').innerText(), /^My boards/);
  await menu(app, 'previous-tab');
  await page.waitForFunction(t => document.querySelector('[aria-description="Click to rename"]')?.textContent.includes(t), first, {timeout: 10000});
  // Each tab keeps its place: the board's tab shows the board again.
  await menu(app, 'next-tab');
  await page.waitForFunction(() => document.querySelector('[data-wc=desktop-tab][aria-selected=true]')?.textContent.includes('My boards'));
  await menu(app, 'close-tab');
  await page.waitForFunction(() => document.querySelectorAll('[data-wc=desktop-tab]').length === 1);
  await app.evaluate(({Menu}) => { if (!Menu.getApplicationMenu().getMenuItemById('reopen-tabs').enabled) throw new Error('Reopen is off'); });
  await menu(app, 'reopen-tabs');
  await page.waitForFunction(() => document.querySelectorAll('[data-wc=desktop-tab]').length === 2);
  // The tab's menu: duplicate, pin.
  await page.locator('[data-wc=desktop-tab]').first().click({button: 'right'});
  await page.locator('[data-wc=duplicate-tab]').click();
  await page.waitForFunction(() => document.querySelectorAll('[data-wc=desktop-tab]').length === 3);
  await page.locator('[data-wc=desktop-tab]').last().click({button: 'right'});
  await page.locator('[data-wc=pin-tab]').click();
  await page.waitForFunction(() => !document.querySelector('[data-wc=desktop-tab]').querySelector('[data-wc=desktop-tab-close]'));
  // Close the extra tabs again: back to the board alone.
  await page.locator('[data-wc=desktop-tab]').first().click({button: 'right'});
  await page.locator('[data-wc=pin-tab]').click();
  const boardTab = page.locator('[data-wc=desktop-tab]', {hasText: first}).first();
  await boardTab.click({button: 'right'});
  await page.locator('[data-wc=close-other-tabs]').click();
  await page.waitForFunction(() => document.querySelectorAll('[data-wc=desktop-tab]').length === 1);
  await page.waitForFunction(t => document.querySelector('[aria-description="Click to rename"]')?.textContent.includes(t), first, {timeout: 10000});
  // The tab's history: a new board, then Back.
  await menu(app, 'new-board');
  await page.waitForFunction(t => !document.querySelector('[aria-description="Click to rename"]')?.textContent.includes(t), first, {timeout: 10000});
  await menu(app, 'back');
  await page.waitForFunction(t => document.querySelector('[aria-description="Click to rename"]')?.textContent.includes(t), first, {timeout: 10000});
});

await check('menus: Interface Scale, Keyboard Shortcuts, Find, Paste and Match Style', async () => {
  const zoom = () => app.evaluate(({BrowserWindow}) => BrowserWindow.getAllWindows()[0].webContents.getZoomFactor());
  await menu(app, 'interface-zoom-in');
  assert.equal(await zoom(), 1.1);
  const label = await app.evaluate(({Menu}) => Menu.getApplicationMenu().getMenuItemById('current-interface-scale').label);
  assert.equal(label, '110%');
  await menu(app, 'interface-reset-zoom');
  assert.equal(await zoom(), 1);
  await menu(app, 'keyboard-shortcuts');
  await page.locator('#kb-shortcuts-title').waitFor({timeout: 5000});
  await page.keyboard.press('Escape');
  const items = await app.evaluate(({Menu}) => ['find', 'search', 'paste-and-match-style', 'toggle-sidebar', 'zoom-in', 'new-window', 'reset-app-data']
    .filter(id => !Menu.getApplicationMenu().getMenuItemById(id)));
  assert.deepEqual(items, [], 'menu items there');
  // Toggle Sidebar presses CmdOrCtrl+E in the page (its own shortcut).
  const navbarShown = () => page.evaluate(() => { const r = document.querySelector('[id^=navbar]')?.getBoundingClientRect(); return !!r && r.right > 10; });
  const shown = await navbarShown();
  await menu(app, 'toggle-sidebar');
  await page.waitForFunction(s => { const r = document.querySelector('[id^=navbar]')?.getBoundingClientRect(); return (!!r && r.right > 10) !== s; }, shown, {timeout: 5000});
  await menu(app, 'toggle-sidebar');
  await page.waitForFunction(s => { const r = document.querySelector('[id^=navbar]')?.getBoundingClientRect(); return (!!r && r.right > 10) === s; }, shown, {timeout: 5000});
  const updates = await app.evaluate(({Menu}) => !!Menu.getApplicationMenu().getMenuItemById('check-for-updates'));
  assert.equal(updates, false, 'no update check without an update feed');
});

await check('File → New Window opens another window on the same library', async () => {
  const opened = app.waitForEvent('window');
  await menu(app, 'new-window');
  const second = await opened;
  await second.locator('[aria-description="Create new…"]').first().waitFor({timeout: 30000});
  const count = async p => (await boardTitles(p)).length;
  await second.waitForFunction(n => document.querySelectorAll('[id^=navbar] [data-wc=item]').length === n, await count(page), {timeout: 10000});
  // A board made in the first window shows in the second.
  await app.evaluate(({BrowserWindow}) => BrowserWindow.getAllWindows().find(w => !w.webContents.getURL().includes('window='))?.focus());
  const before = await count(second);
  await menu(app, 'new-board');
  await second.waitForFunction(n => document.querySelectorAll('[id^=navbar] [data-wc=item]').length === n + 1, before, {timeout: 10000});
  assert.equal(await second.evaluate(() => document.querySelectorAll('[data-wc=desktop-tab]').length), 1, 'its own tabs');
  await second.close();
});

await check('File → Connect to a Server… opens the server in its own window', async () => {
  const dialogWindow = app.waitForEvent('window');
  await menu(app, 'connect');
  const dialog = await dialogWindow;
  await dialog.waitForLoadState();
  const serverWindow = app.waitForEvent('window');
  await dialog.locator('#url').fill(serverUrl);
  await dialog.locator('#connect').click();
  const remote = await serverWindow;
  await remote.waitForLoadState();
  assert.equal(await remote.locator('h1').innerText(), 'Boards server');
  assert.equal(await remote.evaluate(() => typeof window.boardsDesktop), 'undefined', 'servers get no desktop bridge');
  await remote.close();
});

await check('File → Sync with a Server… signs the library in to a server', async () => {
  await menu(app, 'sync');
  await page.locator('[data-wc=server-sync-dialog]').waitFor({timeout: 10000});
  await page.locator('[data-wc=sync-server-address]').fill(serverUrl);
  await page.locator('[data-wc=sync-sign-in]').click();
  await page.waitForFunction(() => window.__boardsLocalSync?.connected(), null, {timeout: 15000});
  await page.locator('[data-wc=sync-board-list]').waitFor();
  assert.match(await page.locator('[data-wc=server-sync-dialog]').innerText(), /desk@test\.dev/);
  for (let i = 0; i < 20 && app.windows().length > 1; i++) await page.waitForTimeout(100);
  assert.equal(app.windows().length, 1, 'the sign-in window closed');
  await page.keyboard.press('Escape');
});

await check('a boards://open link opens the server page in its own window, as the desktop app', async () => {
  const opened = app.waitForEvent('window');
  const target = `${serverUrl}/plan-abc123`;
  await app.evaluate(({app}, url) => app.emit('open-url', {preventDefault() {}}, url), 'boards://open?url=' + encodeURIComponent(target));
  const remote = await opened;
  await remote.waitForLoadState();
  assert.equal(remote.url(), target);
  assert.match(await remote.evaluate(() => navigator.userAgent), / BoardsDesktop\//);
  await remote.close();
});

errors.push(...page.errors);
await app.close();
({app, page} = await launch());

await check('after a restart the library is still there, without the tour', async () => {
  await page.waitForTimeout(2500);
  assert.equal((await boardTitles(page)).filter(t => t === 'Sample board').length, 2);
  assert.equal(await page.locator('[data-wc=tour]').count(), 0);
  assert.equal((await tabTitles(page)).length, 1, 'the tabs are kept');
  await shot(page, 'restarted');
  const recent = await app.evaluate(({Menu}) => Menu.getApplicationMenu().items
    .find(i => i.label === 'File').submenu.items.find(i => i.label === 'Recent Servers').submenu.items.map(i => i.label));
  assert.ok(recent.some(label => label.startsWith(serverUrl)), 'the server is in Recent Servers: ' + recent.join(', '));
});

await check('no page errors', async () => {
  assert.deepEqual([...errors, ...page.errors], []);
});

await app.close();
server.close();
const failed = results.filter(([s]) => s === 'FAIL').length;
console.log(failed ? `${failed} of ${results.length} checks failed` : `all ${results.length} checks passed`);
process.exit(failed ? 1 : 0);
