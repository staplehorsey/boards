// Small JSON settings kept in the app's user data folder: the window's
// bounds and the recently used servers.
const fs = require('node:fs');
const path = require('node:path');

const MAX_RECENT = 8;

class Settings {
  constructor(file) {
    this.file = file;
    try { this.data = JSON.parse(fs.readFileSync(file, 'utf8')) || {}; } catch { this.data = {}; }
  }

  get(key, fallback) { return this.data[key] ?? fallback; }

  set(key, value) {
    this.data[key] = value;
    try {
      fs.mkdirSync(path.dirname(this.file), {recursive: true});
      const tmp = this.file + '.tmp';
      fs.writeFileSync(tmp, JSON.stringify(this.data, null, 2));
      fs.renameSync(tmp, this.file);
    } catch (error) {
      console.warn('Could not save settings', error);
    }
  }

  recentServers() { return this.get('recentServers', []).filter(s => s && typeof s.url === 'string'); }

  addRecentServer(url) {
    const rest = this.recentServers().filter(s => s.url !== url);
    this.set('recentServers', [{url, openedAt: new Date().toISOString()}, ...rest].slice(0, MAX_RECENT));
  }

  clearRecentServers() { this.set('recentServers', []); }

  // Help → Troubleshooting → Reset App Data.
  clear() {
    this.data = {};
    try { fs.rmSync(this.file, {force: true}); } catch (error) { console.warn('Could not remove settings', error); }
  }
}

// Window bounds worth restoring: on a display that's still connected (at
// least partly visible), and not smaller than the minimum size.
function restorableBounds(saved, displays, minimum = {width: 800, height: 560}) {
  if (!saved || ![saved.x, saved.y, saved.width, saved.height].every(Number.isFinite)) return null;
  const width = Math.max(saved.width, minimum.width), height = Math.max(saved.height, minimum.height);
  const visible = displays.some(({workArea: a}) =>
    saved.x < a.x + a.width - 50 && saved.x + width > a.x + 50 && saved.y < a.y + a.height - 50 && saved.y + height > a.y);
  return visible ? {x: saved.x, y: saved.y, width, height} : null;
}

module.exports = {Settings, restorableBounds, MAX_RECENT};
