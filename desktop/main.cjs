// Boards Desktop: the main process.
//
// The app window runs the bundled client (copied into ./app by
// scripts/copy-client.mjs) in its local mode, served from disk under
// boards://app/ with a strict CSP. The library lives in the window's
// persistent storage (IndexedDB in the user data folder), and moves in and
// out as .boards files through native dialogs, the OS (file association,
// double-click, dock) and drag and drop. File → Connect to a server… opens a
// Boards server in its own window and session.
const {app, BrowserWindow, Menu, dialog, ipcMain, protocol, screen, session, shell} = require('electron');
const crypto = require('node:crypto');
const fs = require('node:fs');
const path = require('node:path');
const {SCHEME, HOST, APP_ORIGIN, CSP, mimeType, resolveAppFile, boardsFilesIn, normalizeServerUrl, originOf,
  desktopLinkTarget, desktopLinksIn} = require('./lib/files.cjs');
const {Settings, restorableBounds} = require('./lib/settings.cjs');

const APP_ROOT = path.join(__dirname, 'app');
const PRELOAD = path.join(__dirname, 'preload.cjs');
const isMac = process.platform === 'darwin';
const MAX_IMPORT_BYTES = 1024 * 1024 * 1024;
const DOCS_URL = 'https://github.com/staplehorsey/boards/blob/main/docs/EDITIONS.md';

// Tests (and people who want a separate library) can point the app at another
// user data folder.
if (process.env.BOARDS_DESKTOP_USER_DATA) app.setPath('userData', path.resolve(process.env.BOARDS_DESKTOP_USER_DATA));

protocol.registerSchemesAsPrivileged([{
  scheme: SCHEME,
  privileges: {standard: true, secure: true, supportFetchAPI: true, corsEnabled: true, stream: true, codeCache: true}
}]);

let settings;
let mainWindow = null;
// What the page says its menus can do now (local/desktop.cljs, menu-state),
// per app window; the menus show the focused one's.
const DEFAULT_MENU_STATE = {canCreateTab: true, multipleTabs: false, canReopenTabs: false, multipleTabsToReopen: false,
  canGoBack: false, canGoForward: false, fileType: null};
let rendererReady = false;
const pendingFiles = [];
const serverWindows = new Set();

// ---------------------------------------------------------------------------
// Single instance: a second launch (e.g. double-clicking a .boards file on
// Windows or Linux) hands its files to the running app.

if (!app.requestSingleInstanceLock()) {
  app.quit();
} else {
  app.on('second-instance', (_event, argv) => {
    const links = desktopLinksIn(argv);
    if (!links.length) showMainWindow();
    for (const file of boardsFilesIn(argv)) openBoardsFile(file);
    for (const link of links) openDesktopLink(link);
  });
}

// macOS delivers opened files (Finder, dock) as events, possibly before ready.
app.on('will-finish-launching', () => {
  app.on('open-file', (event, file) => {
    event.preventDefault();
    if (/\.boards$/i.test(file)) openBoardsFile(file);
  });
  // macOS hands boards:// links over as events (Windows and Linux in argv).
  app.on('open-url', (event, url) => {
    event.preventDefault();
    const target = desktopLinkTarget(url);
    if (target) openDesktopLink(target);
  });
});

// ---------------------------------------------------------------------------
// Serving the client

function serveApp() {
  protocol.handle(SCHEME, async request => {
    const url = new URL(request.url);
    if (url.host !== HOST || (request.method !== 'GET' && request.method !== 'HEAD')) {
      return new Response('Not found', {status: 404, headers: {'content-type': 'text/plain'}});
    }
    const file = resolveAppFile(APP_ROOT, url.pathname);
    if (!file) return new Response('Not found', {status: 404, headers: {'content-type': 'text/plain'}});
    const body = await fs.promises.readFile(file);
    return new Response(request.method === 'HEAD' ? null : body, {
      headers: {
        'content-type': mimeType(file),
        'content-security-policy': CSP,
        'x-content-type-options': 'nosniff',
        'cross-origin-opener-policy': 'same-origin',
        'cache-control': 'no-cache'
      }
    });
  });
}

// ---------------------------------------------------------------------------
// Web contents rules: no navigation away from the page's own origin (links
// open in the system browser), no webviews, few permissions.

const isWebUrl = url => /^https?:$/.test(url.protocol);
const parseUrl = text => { try { return new URL(text); } catch { return null; } };

function openExternal(text) {
  const url = parseUrl(text);
  if (url && (isWebUrl(url) || url.protocol === 'mailto:')) shell.openExternal(url.href);
}

function secureContents(contents, {origin, allowWebNavigation = false, windowOptions}) {
  contents.on('will-navigate', (event, target) => {
    const url = parseUrl(target);
    if (url && originOf(url) === origin) return;
    if (url && allowWebNavigation && isWebUrl(url)) return; // a server's sign-in pages
    event.preventDefault();
    openExternal(target);
  });
  contents.on('will-redirect', (event, target) => {
    const url = parseUrl(target);
    if (url && (originOf(url) === origin || (allowWebNavigation && isWebUrl(url)))) return;
    event.preventDefault();
  });
  contents.setWindowOpenHandler(({url: target}) => {
    const url = parseUrl(target);
    if (url && originOf(url) === origin) return {action: 'allow', overrideBrowserWindowOptions: windowOptions()};
    openExternal(target);
    return {action: 'deny'};
  });
}

app.on('web-contents-created', (_event, contents) => {
  contents.on('will-attach-webview', event => event.preventDefault());
});

const ALLOWED_PERMISSIONS = new Set(['clipboard-sanitized-write', 'clipboard-read', 'fullscreen', 'notifications']);

function limitPermissions(ses) {
  ses.setPermissionRequestHandler((_contents, permission, callback) => callback(ALLOWED_PERMISSIONS.has(permission)));
  ses.setPermissionCheckHandler((_contents, permission) => ALLOWED_PERMISSIONS.has(permission));
}

// ---------------------------------------------------------------------------
// The app window

function appWindowOptions() {
  return {
    minWidth: 800,
    minHeight: 560,
    title: 'Boards',
    backgroundColor: '#1b2129',
    webPreferences: {preload: PRELOAD, contextIsolation: true, nodeIntegration: false, sandbox: true, webSecurity: true, spellcheck: true}
  };
}

// App windows. The first is the main one: its place on screen is kept, and
// it syncs with a server (local.sync); File → New Window opens more, on the
// same library (local/windows.cljs keeps their boards the same).
const appWindows = new Set();
const readyContents = new Set();
const menuStates = new Map();
let windowCount = 0;

function isAppWindow(win) { return !!win && appWindows.has(win) && !win.isDestroyed(); }

function createMainWindow({secondary = false} = {}) {
  const saved = settings.get('window', {});
  const restored = !secondary && restorableBounds(saved.bounds, screen.getAllDisplays());
  const offset = secondary && isAppWindow(mainWindow) ? mainWindow.getBounds() : null;
  const bounds = restored || (offset ? {x: offset.x + 28, y: offset.y + 28, width: offset.width, height: offset.height} : {width: 1280, height: 860});
  const win = new BrowserWindow({...appWindowOptions(), ...bounds, show: false});
  const windowKey = secondary ? `w${++windowCount}` : 'main';
  if (!secondary && saved.maximized) win.maximize();
  if (!secondary && saved.fullScreen) win.setFullScreen(true);
  win.once('ready-to-show', () => { if (!process.env.BOARDS_DESKTOP_HIDDEN) win.show(); });
  const contentsId = win.webContents.id;

  if (!secondary) {
    let saveTimer = null;
    const saveState = () => {
      if (win.isDestroyed()) return;
      settings.set('window', {bounds: win.getNormalBounds(), maximized: win.isMaximized(), fullScreen: win.isFullScreen()});
    };
    const saveSoon = () => { clearTimeout(saveTimer); saveTimer = setTimeout(saveState, 400); };
    for (const event of ['resize', 'move', 'maximize', 'unmaximize', 'enter-full-screen', 'leave-full-screen']) win.on(event, saveSoon);
    win.on('close', () => { clearTimeout(saveTimer); saveState(); });
  }
  win.on('focus', () => { mainWindow = win; buildMenu(); });
  win.on('closed', () => {
    appWindows.delete(win);
    readyContents.delete(contentsId);
    menuStates.delete(contentsId);
    if (mainWindow === win) { mainWindow = [...appWindows].pop() || null; rendererReady = !!mainWindow && readyContents.has(mainWindow.webContents.id); }
  });

  // A reload or a crash means the page must say it's ready again.
  win.webContents.on('did-start-navigation', (details) => {
    if (details.isMainFrame && !details.isSameDocument) { readyContents.delete(contentsId); if (win === mainWindow) rendererReady = false; }
  });
  win.webContents.setZoomFactor(interfaceScale());
  win.webContents.on('did-finish-load', () => win.webContents.setZoomFactor(interfaceScale()));
  secureContents(win.webContents, {origin: APP_ORIGIN, windowOptions: appWindowOptions});
  // The app's own links that ask for a new window (Open in new tab) open in a new tab.
  win.webContents.setWindowOpenHandler(({url: target}) => {
    const url = parseUrl(target);
    if (url && originOf(url) === APP_ORIGIN) win.webContents.send('boards:command', 'open-in-new-tab', url.href);
    else openExternal(target);
    return {action: 'deny'};
  });

  if (!fs.existsSync(path.join(APP_ROOT, 'index.html'))) {
    dialog.showErrorBox('Boards is missing its app files', 'Run `npm run client` in the desktop folder, then start Boards again.');
  }
  win.loadURL(APP_ORIGIN + '/' + (secondary ? `?window=${windowKey}` : ''));
  appWindows.add(win);
  mainWindow = win;
  rendererReady = false;
  return win;
}

function showMainWindow() {
  if (!app.isReady()) return null;
  const win = isAppWindow(mainWindow) ? mainWindow : createMainWindow();
  if (win.isMinimized()) win.restore();
  if (!process.env.BOARDS_DESKTOP_HIDDEN) win.show();
  win.focus();
  return win;
}

// The menus' commands go to the app window in front.
function sendCommand(command, payload) {
  const focused = BrowserWindow.getFocusedWindow();
  const win = isAppWindow(focused) ? focused : showMainWindow();
  if (win && readyContents.has(win.webContents.id)) win.webContents.send('boards:command', command, payload);
  else pendingFiles.push([command, payload]);
}

function flushPending() {
  while (isAppWindow(mainWindow) && readyContents.has(mainWindow.webContents.id) && pendingFiles.length) {
    const [command, payload] = pendingFiles.shift();
    mainWindow.webContents.send('boards:command', command, payload);
  }
}

// Interface scale (View → Interface Scale): the app windows' zoom, kept in
// the settings. Original: desktop.menu's interface-zoom-in/out/reset (75% to 300%).
const SCALES = [0.75, 0.8, 0.9, 1, 1.1, 1.25, 1.5, 1.75, 2, 2.5, 3];
function interfaceScale() {
  const v = Number(settings?.get('interfaceScale', 1));
  return SCALES.includes(v) ? v : 1;
}
function setInterfaceScale(step) {
  const i = SCALES.indexOf(interfaceScale());
  const next = step === 0 ? 1 : SCALES[Math.max(0, Math.min(SCALES.length - 1, i + step))];
  settings.set('interfaceScale', next);
  for (const win of appWindows) if (!win.isDestroyed()) win.webContents.setZoomFactor(next);
  buildMenu();
}

// Presses `accelerator`'s keys in the page, for menu items that show a
// shortcut the page itself handles (Find, Search, Zoom, Toggle Sidebar).
function pressInPage(win, key, modifiers) {
  if (!isAppWindow(win)) return;
  const mods = modifiers.map(m => (m === 'CmdOrCtrl' ? (isMac ? 'meta' : 'control') : m));
  win.webContents.focus();
  win.webContents.sendInputEvent({type: 'keyDown', keyCode: key, modifiers: mods});
  win.webContents.sendInputEvent({type: 'keyUp', keyCode: key, modifiers: mods});
}

// Imports a .boards file from disk into the library.
async function openBoardsFile(file) {
  if (!app.isReady()) { app.whenReady().then(() => openBoardsFile(file)); return; }
  try {
    const {size} = await fs.promises.stat(file);
    if (size > MAX_IMPORT_BYTES) throw new Error('The file is too large to import.');
    const data = await fs.promises.readFile(file);
    app.addRecentDocument(file);
    sendCommand('open-file', {name: path.basename(file), data: new Uint8Array(data.buffer, data.byteOffset, data.byteLength)});
  } catch (error) {
    dialog.showErrorBox('Could not open file', `${path.basename(file)}: ${error.message}`);
  }
}

// ---------------------------------------------------------------------------
// The page's requests (window.boardsDesktop, preload.cjs)

const fromAppPage = event => {
  const url = parseUrl(event.senderFrame?.url || '');
  return !!url && originOf(url) === APP_ORIGIN;
};

const windowOf = event => BrowserWindow.fromWebContents(event.sender) || mainWindow;

function exportFolder() {
  const last = settings.get('lastFolder');
  return last && fs.existsSync(last) ? last : app.getPath('documents');
}

function registerIpc() {
  ipcMain.handle('boards:save-file', async (event, {defaultName, data} = {}) => {
    if (!fromAppPage(event) || !(data instanceof Uint8Array)) throw new Error('Not allowed');
    const name = String(defaultName || 'Boards.boards').replace(/[\\/:*?"<>|\u0000-\u001f]+/g, ' ').slice(0, 120);
    const {canceled, filePath} = await dialog.showSaveDialog(windowOf(event), {
      title: 'Export',
      buttonLabel: 'Export',
      defaultPath: path.join(exportFolder(), name),
      filters: [{name: 'Boards file', extensions: ['boards']}]
    });
    if (canceled || !filePath) return null;
    const target = /\.boards$/i.test(filePath) ? filePath : filePath + '.boards';
    await fs.promises.writeFile(target, data);
    settings.set('lastFolder', path.dirname(target));
    app.addRecentDocument(target);
    return target;
  });

  ipcMain.handle('boards:open-file', async event => {
    if (!fromAppPage(event)) throw new Error('Not allowed');
    const file = await chooseBoardsFile(windowOf(event));
    if (!file) return null;
    const data = await fs.promises.readFile(file);
    return {name: path.basename(file), data: new Uint8Array(data.buffer, data.byteOffset, data.byteLength)};
  });

  ipcMain.on('boards:show-message', (event, message) => {
    if (!fromAppPage(event)) return;
    dialog.showMessageBox(windowOf(event), {type: 'info', message: String(message).slice(0, 2000), buttons: ['OK']});
  });

  ipcMain.on('boards:ready', event => {
    const win = BrowserWindow.fromWebContents(event.sender);
    if (!fromAppPage(event) || !isAppWindow(win)) return;
    readyContents.add(event.sender.id);
    if (win === mainWindow) rendererReady = true;
    flushPending();
  });

  ipcMain.on('boards:menu-state', (event, state) => {
    if (!fromAppPage(event) || !state || typeof state !== 'object') return;
    const next = {};
    for (const k of Object.keys(DEFAULT_MENU_STATE)) next[k] = typeof DEFAULT_MENU_STATE[k] === 'boolean' ? Boolean(state[k]) : (state[k] ?? null);
    const before = JSON.stringify(menuStates.get(event.sender.id) || null);
    menuStates.set(event.sender.id, next);
    if (before !== JSON.stringify(next)) buildMenu();
  });

  ipcMain.on('boards:open-paths', (event, paths) => {
    if (!fromAppPage(event) || !Array.isArray(paths)) return;
    for (const file of paths) if (typeof file === 'string' && /\.boards$/i.test(file)) openBoardsFile(file);
  });

  ipcMain.handle('boards:connect-server', async (event, url) => {
    if (!fromAppPage(event)) throw new Error('Not allowed');
    return signInToServer(String(url || ''), windowOf(event));
  });

  ipcMain.handle('connect:recent-servers', () => settings.recentServers());
  ipcMain.on('connect:connect', (event, url) => {
    BrowserWindow.fromWebContents(event.sender)?.close();
    connectToServer(url);
  });
  ipcMain.on('connect:cancel', event => BrowserWindow.fromWebContents(event.sender)?.close());
}

async function chooseBoardsFile(win) {
  const {canceled, filePaths} = await dialog.showOpenDialog(win, {
    title: 'Import',
    buttonLabel: 'Import',
    defaultPath: exportFolder(),
    properties: ['openFile'],
    filters: [{name: 'Boards files', extensions: ['boards', 'json']}]
  });
  return canceled || !filePaths?.length ? null : filePaths[0];
}

// ---------------------------------------------------------------------------
// Servers

function showConnectDialog() {
  const parent = BrowserWindow.getFocusedWindow() || mainWindow || undefined;
  const win = new BrowserWindow({
    parent, modal: !!parent, width: 460, height: 380, resizable: false, minimizable: false,
    maximizable: false, fullscreenable: false, title: 'Connect to a server', show: false, autoHideMenuBar: true,
    webPreferences: {preload: path.join(__dirname, 'connect/connect-preload.cjs'), contextIsolation: true, nodeIntegration: false, sandbox: true}
  });
  win.setMenu(null);
  // The dialog never navigates or opens windows.
  secureContents(win.webContents, {origin: 'boards-connect-dialog:', windowOptions: () => ({})});
  win.once('ready-to-show', () => win.show());
  win.loadFile(path.join(__dirname, 'connect/connect.html'));
}

// Each server gets its own persistent session, so its sign-in and storage
// stay apart from the local library and from other servers.
function serverPartition(origin) {
  return 'persist:server-' + crypto.createHash('sha256').update(origin).digest('hex').slice(0, 16);
}

// "Open in desktop app" (desktop.links in the client): a server's page,
// from a boards://open?url= link, opens in a window of its own.
function openDesktopLink(target) {
  if (!app.isReady()) { app.whenReady().then(() => openDesktopLink(target)); return; }
  const win = connectToServer(target);
  if (win) { win.show(); win.focus(); }
}

// The boards: protocol for those links. A packaged app registers it on
// install (electron-builder.yml `protocols`); from source it registers this
// Electron with the app's folder. Tests (a user data folder of their own) don't.
function registerProtocolClient() {
  if (process.env.BOARDS_DESKTOP_USER_DATA || process.env.BOARDS_DESKTOP_NO_PROTOCOL) return;
  if (app.isPackaged) app.setAsDefaultProtocolClient('boards');
  else if (process.argv[1]) app.setAsDefaultProtocolClient('boards', process.execPath, [path.resolve(process.argv[1])]);
}

// Servers' pages in the app say so in their user agent, so a server's client
// knows the account has the desktop app (desktop.links.state).
function markDesktop(contents) {
  contents.setUserAgent(`${contents.getUserAgent()} BoardsDesktop/${app.getVersion()}`);
}

function connectToServer(input) {
  const href = normalizeServerUrl(input);
  if (!href) {
    dialog.showErrorBox('Not a server address', 'Enter an http or https address, like boards.example.com.');
    return null;
  }
  const {origin} = new URL(href);
  const partition = serverPartition(origin);
  limitPermissions(session.fromPartition(partition));
  const options = () => ({
    width: 1280, height: 860, minWidth: 800, minHeight: 560, title: origin,
    webPreferences: {partition, contextIsolation: true, nodeIntegration: false, sandbox: true, webSecurity: true, spellcheck: true}
  });
  const win = new BrowserWindow(options());
  markDesktop(win.webContents);
  secureContents(win.webContents, {origin, allowWebNavigation: true, windowOptions: options});
  win.on('closed', () => serverWindows.delete(win));
  serverWindows.add(win);
  win.webContents.on('did-fail-load', (_e, code, description, url, isMainFrame) => {
    if (isMainFrame && code !== -3) dialog.showErrorBox('Could not connect', `${url}\n${description}`);
  });
  win.loadURL(href);
  settings.addRecentServer(href);
  buildMenu();
  return win;
}

// Signing the app window's library in to a server, to sync boards with it
// (docs/DISTRIBUTION.md, "Connecting a local edition"). `connectUrl` is the
// server's /auth/connect page; the person signs in there and allows the app,
// and the server redirects to /auth/connect/done#token=…&state=…, which is
// read here (the page never gets to run). Resolves with {token, state, server}
// or {error, state}, or null when the window is closed first.
function signInToServer(connectUrl, parent) {
  const url = parseUrl(connectUrl);
  if (!url || !isWebUrl(url) || url.pathname !== '/auth/connect') return Promise.resolve(null);
  const origin = originOf(url);
  const partition = serverPartition(origin);
  limitPermissions(session.fromPartition(partition));
  const options = () => ({
    width: 520, height: 700, minWidth: 420, minHeight: 520, title: `Sign in to ${url.host}`, autoHideMenuBar: true,
    webPreferences: {partition, contextIsolation: true, nodeIntegration: false, sandbox: true, webSecurity: true}
  });
  const win = new BrowserWindow({...options(), parent: parent || undefined});
  win.setMenu(null);
  secureContents(win.webContents, {origin, allowWebNavigation: true, windowOptions: options});
  return new Promise(resolve => {
    let answered = false;
    const answer = value => {
      if (answered) return;
      answered = true;
      resolve(value);
      if (!win.isDestroyed()) win.close();
    };
    const check = (event, target) => {
      const done = parseUrl(target);
      if (!done || originOf(done) !== origin || done.pathname !== '/auth/connect/done') return;
      event?.preventDefault?.();
      const params = new URLSearchParams(done.hash.slice(1));
      answer(params.get('token')
        ? {token: params.get('token'), state: params.get('state'), server: origin}
        : {error: params.get('error') || 'cancelled', state: params.get('state')});
    };
    win.webContents.on('will-redirect', check);
    win.webContents.on('will-navigate', check);
    win.webContents.on('did-navigate', (_event, target) => check(null, target));
    win.webContents.on('did-fail-load', (_e, code, description, failed, isMainFrame) => {
      if (isMainFrame && code !== -3 && !answered) {
        dialog.showErrorBox('Could not reach the server', `${failed}\n${description}`);
        answer(null);
      }
    });
    win.on('closed', () => answer(null));
    win.loadURL(url.href);
    settings.addRecentServer(origin);
  });
}

// ---------------------------------------------------------------------------
// Menus. Shortcuts avoid the app's own (it uses Cmd/Ctrl with 0, A, B, D, E,
// G, I, J, K, R, Y, Z and arrows, Shift+Cmd/Ctrl+D/G/I/Z, Alt+Cmd/Ctrl+N);
// the page sees key presses first, so the Edit roles only act when the app
// doesn't handle a key.

function focusedMenuState() {
  const win = BrowserWindow.getFocusedWindow();
  const target = isAppWindow(win) ? win : mainWindow;
  return {...DEFAULT_MENU_STATE, ...(isAppWindow(target) ? menuStates.get(target.webContents.id) : null)};
}

// A menu item showing a shortcut the page handles itself: the key goes to the
// page as usual (registerAccelerator: false), and a click presses it there.
const pageKey = (label, key, modifiers, extra = {}) => ({
  label,
  accelerator: [...modifiers, key === '=' ? 'Plus' : key].join('+'),
  registerAccelerator: false,
  click: (_item, win) => pressInPage(isAppWindow(win) ? win : mainWindow, key, modifiers),
  ...extra
});

// Original: desktop.menu.mac / desktop.menu.windows (main.js:237028, 299169).
function buildMenu() {
  const menuState = focusedMenuState();
  const recent = settings.recentServers();
  const scale = interfaceScale();
  const file = {
    label: 'File',
    submenu: [
      {id: 'new-window', label: 'New Window', accelerator: 'CmdOrCtrl+N', click: () => createMainWindow({secondary: true})},
      {id: 'new-tab', label: 'New Tab', accelerator: 'CmdOrCtrl+T', enabled: menuState.canCreateTab, click: () => sendCommand('new-tab')},
      {id: 'new-board', label: 'New Board', accelerator: 'CmdOrCtrl+Alt+N', click: () => sendCommand('new-board')},
      {type: 'separator'},
      {id: 'import', label: 'Import…', accelerator: 'CmdOrCtrl+O', click: async () => {
        const chosen = await chooseBoardsFile(BrowserWindow.getFocusedWindow() || mainWindow);
        if (chosen) openBoardsFile(chosen);
      }},
      {id: 'export', label: 'Export…', accelerator: 'CmdOrCtrl+Shift+S', click: () => sendCommand('export-current')},
      {id: 'export-library', label: 'Export All Boards…', click: () => sendCommand('export-library')},
      {type: 'separator'},
      {id: 'sync', label: 'Sync with a Server…', click: () => sendCommand('show-sync')},
      {id: 'connect', label: 'Connect to a Server…', click: showConnectDialog},
      {label: 'Recent Servers', submenu: recent.length
        ? [...recent.map(({url}) => ({label: url, click: () => connectToServer(url)})),
           {type: 'separator'},
           {label: 'Clear Recent Servers', click: () => { settings.clearRecentServers(); buildMenu(); }}]
        : [{label: 'No Recent Servers', enabled: false}]},
      {type: 'separator'},
      menuState.multipleTabs
        ? {id: 'close-tab', label: 'Close Tab', accelerator: 'CmdOrCtrl+W', click: () => sendCommand('close-tab')}
        : {id: 'close-window', label: 'Close Window', accelerator: 'CmdOrCtrl+W', click: (_item, win) => win?.close()},
      ...(isMac ? [] : [{role: 'quit', label: 'Exit'}])
    ]
  };
  const edit = {
    label: 'Edit',
    submenu: [
      {role: 'undo'},
      {role: 'redo'},
      {type: 'separator'},
      {role: 'cut'},
      {role: 'copy'},
      {role: 'paste'},
      {id: 'paste-and-match-style', role: 'pasteAndMatchStyle', label: 'Paste and Match Style', accelerator: 'CmdOrCtrl+Shift+V'},
      {role: 'delete'},
      {role: 'selectAll'},
      {type: 'separator'},
      {label: 'Find', submenu: [
        pageKey('Find in Page', 'F', ['CmdOrCtrl'], {id: 'find'}),
        pageKey('Search', 'J', ['CmdOrCtrl'], {id: 'search'})
      ]},
      ...(isMac ? [{label: 'Speech', submenu: [{role: 'startSpeaking'}, {role: 'stopSpeaking'}]}] : [])
    ]
  };
  // Original: the History menu with desktop.tabs.state's back, forward and reopen.
  const historyMenu = {
    label: 'History',
    submenu: [
      {id: 'back', label: 'Back', accelerator: 'CmdOrCtrl+[', enabled: menuState.canGoBack, click: () => sendCommand('back')},
      {id: 'forward', label: 'Forward', accelerator: 'CmdOrCtrl+]', enabled: menuState.canGoForward, click: () => sendCommand('forward')},
      {type: 'separator'},
      {id: 'reopen-tabs', label: 'Reopen Last Closed Tab' + (menuState.multipleTabsToReopen ? 's' : ''), accelerator: 'CmdOrCtrl+Shift+T',
       enabled: menuState.canReopenTabs, click: () => sendCommand('reopen-tabs')}
    ]
  };
  const windowMenu = {
    role: 'windowMenu',
    submenu: [
      {role: 'minimize'},
      {role: 'zoom'},
      {type: 'separator'},
      {id: 'previous-tab', label: 'Show Previous Tab', accelerator: 'CmdOrCtrl+Shift+[', click: () => sendCommand('previous-tab')},
      {id: 'next-tab', label: 'Show Next Tab', accelerator: 'CmdOrCtrl+Shift+]', click: () => sendCommand('next-tab')},
      // Ctrl+Tab and Ctrl+Shift+Tab too, and CmdOrCtrl+1…9 (9: the last tab), as the original.
      {label: 'Show Next Tab', accelerator: 'Ctrl+Tab', visible: false, acceleratorWorksWhenHidden: true, click: () => sendCommand('next-tab')},
      {label: 'Show Previous Tab', accelerator: 'Ctrl+Shift+Tab', visible: false, acceleratorWorksWhenHidden: true, click: () => sendCommand('previous-tab')},
      ...[1, 2, 3, 4, 5, 6, 7, 8, 9].map(n => ({label: `Tab ${n}`, accelerator: `CmdOrCtrl+${n}`, visible: false,
        acceleratorWorksWhenHidden: true, click: () => sendCommand('select-tab', n)})),
      ...(isMac ? [{type: 'separator'}, {role: 'front'}] : [])
    ]
  };
  // Zoom on a board, text size on a doc (the same keys in the app).
  const doc = menuState.fileType === 'page';
  const view = {
    label: 'View',
    submenu: [
      {id: 'reload', label: 'Reload', accelerator: 'CmdOrCtrl+R', registerAccelerator: false, click: (_item, win) => win?.webContents.reload()},
      {label: 'Toggle Developer Tools', accelerator: isMac ? 'Alt+Command+I' : 'F12', click: (_item, win) => win?.webContents.toggleDevTools()},
      {type: 'separator'},
      pageKey(doc ? 'Larger Text' : 'Zoom In', '=', ['CmdOrCtrl'], {id: 'zoom-in'}),
      pageKey(doc ? 'Smaller Text' : 'Zoom Out', '-', ['CmdOrCtrl'], {id: 'zoom-out'}),
      ...(doc ? [] : [pageKey('Zoom to 100%', '0', ['CmdOrCtrl'], {id: 'zoom-to-100'})]),
      {type: 'separator'},
      {label: 'Interface Scale', submenu: [
        {id: 'current-interface-scale', label: `${Math.round(scale * 100)}%`, enabled: false},
        {id: 'interface-reset-zoom', label: 'Reset to Default', accelerator: 'CmdOrCtrl+Shift+Alt+0', enabled: scale !== 1, click: () => setInterfaceScale(0)},
        {id: 'interface-zoom-in', label: 'Make Larger', accelerator: 'CmdOrCtrl+Shift+Alt+=', enabled: scale < 3, click: () => setInterfaceScale(1)},
        {id: 'interface-zoom-out', label: 'Make Smaller', accelerator: 'CmdOrCtrl+Shift+Alt+-', enabled: scale > 0.75, click: () => setInterfaceScale(-1)}
      ]},
      {type: 'separator'},
      pageKey('Toggle Sidebar', 'E', ['CmdOrCtrl'], {id: 'toggle-sidebar'}),
      {role: 'togglefullscreen'}
    ]
  };
  const help = {
    role: 'help',
    submenu: [
      {id: 'help-center', label: 'Learn Boards', click: () => shell.openExternal(DOCS_URL)},
      {id: 'keyboard-shortcuts', label: 'Keyboard Shortcuts', click: () => sendCommand('keyboard-shortcuts')},
      {id: 'open-sample', label: 'Open the Sample Board', click: () => sendCommand('open-sample')},
      {id: 'show-tour', label: 'Take the Tour', click: () => sendCommand('show-tour')},
      ...(updatesEnabled() ? [{id: 'check-for-updates', label: 'Check for Updates…', click: checkForUpdates}] : []),
      {type: 'separator'},
      {label: 'Troubleshooting', submenu: [
        {label: 'Show Data Folder', click: () => shell.openPath(app.getPath('userData'))},
        {id: 'reset-app-data', label: 'Reset App Data…', click: resetAppData}
      ]},
      ...(isMac ? [] : [{type: 'separator'}, {role: 'about'}])
    ]
  };
  Menu.setApplicationMenu(Menu.buildFromTemplate([
    ...(isMac ? [{role: 'appMenu'}] : []),
    file,
    edit,
    view,
    historyMenu,
    windowMenu,
    help
  ]));
}

// Help → Troubleshooting → Reset App Data: forgets everything this app keeps
// on this computer (the library, settings, sign-ins), after asking, and
// offering to export the boards first. Original: :reset-app-data.
async function resetAppData() {
  const parent = BrowserWindow.getFocusedWindow() || mainWindow || undefined;
  const {response} = await dialog.showMessageBox(parent, {
    type: 'warning',
    message: 'Reset Boards on this computer?',
    detail: 'This deletes every board kept on this computer, your settings and your server sign-ins, then restarts Boards. ' +
      'Boards synced with a server stay on the server.',
    buttons: ['Export All Boards First…', 'Reset', 'Cancel'],
    defaultId: 2,
    cancelId: 2
  });
  if (response === 0) { sendCommand('export-library'); return; }
  if (response !== 1) return;
  await session.defaultSession.clearStorageData();
  await session.defaultSession.clearCache();
  settings.clear();
  app.relaunch();
  app.exit(0);
}

// ---------------------------------------------------------------------------
// Updates

// Auto-update waits for a release feed (docs/DISTRIBUTION.md, "Decisions
// needed"). The switch: BOARDS_UPDATE_URL (or "updateUrl" in settings.json),
// off unless set. With it, Help → Check for Updates… appears; installing
// updates needs electron-updater and `publish` in electron-builder.yml, which
// aren't added until the feed is chosen, so for now it says where to look.
function updateUrl() {
  const url = process.env.BOARDS_UPDATE_URL || settings?.get('updateUrl', null);
  return typeof url === 'string' && /^https:\/\//.test(url) ? url : null;
}
function updatesEnabled() { return !!updateUrl(); }

async function checkForUpdates() {
  const parent = BrowserWindow.getFocusedWindow() || mainWindow || undefined;
  const {response} = await dialog.showMessageBox(parent, {
    type: 'info',
    message: `Boards ${app.getVersion()}`,
    detail: `Updates are published at ${updateUrl()}.`,
    buttons: ['Open', 'Close'],
    defaultId: 0,
    cancelId: 1
  });
  if (response === 0) shell.openExternal(updateUrl());
}

function setupAutoUpdates() {
  // Nothing runs in the background until a release feed is chosen.
}

// ---------------------------------------------------------------------------

app.whenReady().then(() => {
  settings = new Settings(path.join(app.getPath('userData'), 'settings.json'));
  if (process.platform === 'win32') app.setAppUserModelId('com.boards.desktop');
  app.setAboutPanelOptions({applicationName: 'Boards', applicationVersion: app.getVersion()});
  serveApp();
  limitPermissions(session.defaultSession);
  registerIpc();
  buildMenu();
  createMainWindow();
  setupAutoUpdates();
  for (const file of boardsFilesIn(process.argv.slice(1))) openBoardsFile(file);
  for (const link of desktopLinksIn(process.argv.slice(1))) openDesktopLink(link);
  registerProtocolClient();

  app.on('activate', () => { if (!isAppWindow(mainWindow)) createMainWindow(); });
});

app.on('window-all-closed', () => { if (!isMac) app.quit(); });

module.exports = {connectToServer, openBoardsFile, sendCommand};
