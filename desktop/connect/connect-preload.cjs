// Preload of the Connect to a server dialog.
const {contextBridge, ipcRenderer} = require('electron');

contextBridge.exposeInMainWorld('connectDialog', {
  recentServers: () => ipcRenderer.invoke('connect:recent-servers'),
  connect: url => ipcRenderer.send('connect:connect', String(url)),
  cancel: () => ipcRenderer.send('connect:cancel')
});
