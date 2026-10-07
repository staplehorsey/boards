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
const {SCHEME, HOST, APP_ORIGIN, CSP, mimeType, resolveAppFile, boardsFilesIn, normalizeServerUrl, originOf} = require('./lib/files.cjs');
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
// What the page says its menus can do now (local/desktop.cljs, menu-state).
let menuState = {canCreateTab: true, multipleTabs: false, canReopenTabs: false, multipleTabsToReopen: false,
  canGoBack: false, canGoForward: false};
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
    showMainWindow();
    for (const file of boardsFilesIn(argv)) openBoardsFile(file);
  });
}

// macOS delivers opened files (Finder, dock) as events, possibly before ready.
app.on('will-finish-launching', () => {
  app.on('open-file', (event, file) => {
    event.preventDefault();
    if (/\.boards$/i.test(file)) openBoardsFile(file);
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

function createMainWindow() {
  const saved = settings.get('window', {});
  const bounds = restorableBounds(saved.bounds, screen.getAllDisplays()) || {width: 1280, height: 860};
  const win = new BrowserWindow({...appWindowOptions(), ...bounds, show: false});
  if (saved.maximized) win.maximize();
  if (saved.fullScreen) win.setFullScreen(true);
  win.once('ready-to-show', () => { if (!process.env.BOARDS_DESKTOP_HIDDEN) win.show(); });

  let saveTimer = null;
  const saveState = () => {
    if (win.isDestroyed()) return;
    settings.set('window', {bounds: win.getNormalBounds(), maximized: win.isMaximized(), fullScreen: win.isFullScreen()});
  };
  const saveSoon = () => { clearTimeout(saveTimer); saveTimer = setTimeout(saveState, 400); };
  for (const event of ['resize', 'move', 'maximize', 'unmaximize', 'enter-full-screen', 'leave-full-screen']) win.on(event, saveSoon);
  win.on('close', () => { clearTimeout(saveTimer); saveState(); });
  win.on('closed', () => { if (mainWindow === win) { mainWindow = null; rendererReady = false; } });

  // A reload or a crash means the page must say it's ready again.
  win.webContents.on('did-start-navigation', (details) => { if (details.isMainFrame && !details.isSameDocument) rendererReady = false; });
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
  win.loadURL(APP_ORIGIN + '/');
  mainWindow = win;
  return win;
}

function showMainWindow() {
  if (!app.isReady()) return null;
  const win = mainWindow && !mainWindow.isDestroyed() ? mainWindow : createMainWindow();
  if (win.isMinimized()) win.restore();
  if (!process.env.BOARDS_DESKTOP_HIDDEN) win.show();
  win.focus();
  return win;
}

function sendCommand(command, payload) {
  const win = showMainWindow();
  if (win && rendererReady) win.webContents.send('boards:command', command, payload);
  else pendingFiles.push([command, payload]);
}

function flushPending() {
  while (rendererReady && mainWindow && pendingFiles.length) {
    const [command, payload] = pendingFiles.shift();
    mainWindow.webContents.send('boards:command', command, payload);
  }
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
    if (!fromAppPage(event) || !mainWindow || event.sender !== mainWindow.webContents) return;
    rendererReady = true;
    flushPending();
  });

  ipcMain.on('boards:menu-state', (event, state) => {
    if (!fromAppPage(event) || !state || typeof state !== 'object') return;
    const next = {};
    for (const k of Object.keys(menuState)) next[k] = Boolean(state[k]);
    if (JSON.stringify(next) !== JSON.stringify(menuState)) { menuState = next; buildMenu(); }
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

function buildMenu() {
  const recent = settings.recentServers();
  const file = {
    label: 'File',
    submenu: [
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
      ...(isMac ? [] : [{role: 'quit'}])
    ]
  };
  // Original: the History menu (desktop.menu.mac) with desktop.tabs.state's back, forward and reopen.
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
  const view = {
    label: 'View',
    submenu: [
      {label: 'Reload', click: (_item, win) => win?.webContents.reload()},
      {label: 'Toggle Developer Tools', accelerator: isMac ? 'Alt+Command+I' : 'F12', click: (_item, win) => win?.webContents.toggleDevTools()},
      {type: 'separator'},
      {role: 'togglefullscreen'}
    ]
  };
  const help = {
    role: 'help',
    submenu: [
      {id: 'open-sample', label: 'Open the Sample Board', click: () => sendCommand('open-sample')},
      {id: 'show-tour', label: 'Take the Tour', click: () => sendCommand('show-tour')},
      {label: 'Boards Editions and .boards Files', click: () => shell.openExternal(DOCS_URL)},
      {type: 'separator'},
      {label: 'Show Data Folder', click: () => shell.openPath(app.getPath('userData'))},
      ...(isMac ? [] : [{type: 'separator'}, {role: 'about'}])
    ]
  };
  Menu.setApplicationMenu(Menu.buildFromTemplate([
    ...(isMac ? [{role: 'appMenu'}] : []),
    file,
    {role: 'editMenu'},
    view,
    historyMenu,
    windowMenu,
    help
  ]));
}

// ---------------------------------------------------------------------------
// Updates

function setupAutoUpdates() {
  // TODO: auto-update is off: there is no update server yet. To turn it on,
  // add electron-updater, set `publish` in electron-builder.yml (e.g. GitHub
  // releases or a generic server) and call
  // require('electron-updater').autoUpdater.checkForUpdatesAndNotify() here
  // when app.isPackaged.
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

  app.on('activate', () => { if (!mainWindow) createMainWindow(); });
});

app.on('window-all-closed', () => { if (!isMac) app.quit(); });

module.exports = {connectToServer, openBoardsFile, sendCommand};
