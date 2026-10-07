// The app window's preload (sandboxed, context-isolated). It exposes the one
// small API the client uses in the desktop app, window.boardsDesktop (see
// src/cljs/local/portability.cljs and local/desktop.cljs), and turns .boards
// files dropped on the window into imports.
const {contextBridge, ipcRenderer, webUtils} = require('electron');

let commandHandler = null;
ipcRenderer.on('boards:command', (_event, command, payload) => {
  if (commandHandler) commandHandler(command, payload);
});

contextBridge.exposeInMainWorld('boardsDesktop', {
  platform: process.platform,
  // Asks where to save `data` (a Uint8Array) and writes it; resolves with the path, or null.
  saveFile: ({defaultName, data}) => ipcRenderer.invoke('boards:save-file', {defaultName: String(defaultName || 'Boards.boards'), data}),
  // Asks for a .boards file; resolves with {name, data} or null.
  openFile: () => ipcRenderer.invoke('boards:open-file'),
  showMessage: message => ipcRenderer.send('boards:show-message', String(message)),
  // Opens a server's /auth/connect page (`url`) in a sign-in window; resolves
  // with {token, state, server}, {error, state}, or null if it was closed.
  connectServer: url => ipcRenderer.invoke('boards:connect-server', String(url)),
  // What the native menus can do now: {canCreateTab, multipleTabs, canReopenTabs,
  // multipleTabsToReopen, canGoBack, canGoForward} (local/desktop.cljs).
  setMenuState: state => ipcRenderer.send('boards:menu-state', state),
  // `handler(command, payload)` runs the native menus' commands: new-board,
  // import, export-library, export-current, open-sample, show-tour, show-sync, new-tab,
  // close-tab, reopen-tabs, next-tab, previous-tab, select-tab (n), back, forward,
  // open-in-new-tab (url),
  // open-file ({name, data}).
  onCommand: handler => { commandHandler = typeof handler === 'function' ? handler : null; },
  // The page is listening; files opened before now are delivered.
  ready: () => ipcRenderer.send('boards:ready')
});

const boardsFiles = event => [...(event.dataTransfer?.files || [])].filter(f => /\.boards$/i.test(f.name));

window.addEventListener('dragover', event => {
  if ([...(event.dataTransfer?.items || [])].some(i => i.kind === 'file')) event.preventDefault();
}, true);

window.addEventListener('drop', event => {
  const files = boardsFiles(event);
  if (!files.length) return;
  event.preventDefault();
  event.stopPropagation();
  ipcRenderer.send('boards:open-paths', files.map(f => webUtils.getPathForFile(f)).filter(Boolean));
}, true);
