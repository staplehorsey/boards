// Serving the bundled client from disk under boards://app/, and the files
// the app opens. Pure Node so it can be tested without Electron.
const fs = require('node:fs');
const path = require('node:path');

const SCHEME = 'boards';
const HOST = 'app';
const APP_ORIGIN = `${SCHEME}://${HOST}`;

// The page may load only its own files; images and downloads may also be
// blob:/data: URLs it makes itself. Nothing is fetched from the network.
const CSP = [
  "default-src 'self'",
  "script-src 'self'",
  "style-src 'self' 'unsafe-inline'",
  "img-src 'self' data: blob:",
  "font-src 'self' data:",
  "media-src 'self' data: blob:",
  // Servers the library syncs with (local.remote): any web address.
  "connect-src 'self' data: blob: https: http: wss: ws:",
  "worker-src 'self' blob:",
  "object-src 'none'",
  "frame-src 'none'",
  "base-uri 'none'",
  "form-action 'none'",
  "frame-ancestors 'none'"
].join('; ');

const MIME = {
  '.html': 'text/html; charset=utf-8', '.js': 'text/javascript; charset=utf-8', '.mjs': 'text/javascript; charset=utf-8',
  '.css': 'text/css; charset=utf-8', '.json': 'application/json', '.map': 'application/json',
  '.svg': 'image/svg+xml', '.png': 'image/png', '.jpg': 'image/jpeg', '.jpeg': 'image/jpeg', '.gif': 'image/gif',
  '.webp': 'image/webp', '.avif': 'image/avif', '.ico': 'image/x-icon',
  '.woff2': 'font/woff2', '.woff': 'font/woff', '.ttf': 'font/ttf', '.otf': 'font/otf', '.txt': 'text/plain; charset=utf-8'
};

const mimeType = file => MIME[path.extname(file).toLowerCase()] || 'application/octet-stream';

function isFile(file) {
  try { return fs.statSync(file).isFile(); } catch { return false; }
}

// The file under `root` for an app URL path, or null. App routes (paths
// without an extension) get index.html, as on a web server. Never leaves root.
function resolveAppFile(root, pathname) {
  let decoded;
  try { decoded = decodeURIComponent(pathname); } catch { return null; }
  if (decoded.includes('\0')) return null;
  const base = path.resolve(root);
  const file = path.resolve(base, '.' + path.posix.normalize('/' + decoded));
  if (file !== base && !file.startsWith(base + path.sep)) return null;
  if (file !== base && isFile(file)) return file;
  if (!path.extname(decoded) || decoded === '/') {
    const index = path.join(base, 'index.html');
    return isFile(index) ? index : null;
  }
  return null;
}

// Paths of .boards files in a command line (Windows and Linux pass opened
// files as arguments; flags and the app's own path are skipped).
function boardsFilesIn(argv) {
  return argv.filter(arg => typeof arg === 'string' && !arg.startsWith('-') && /\.boards$/i.test(arg) && isFile(arg))
    .map(arg => path.resolve(arg));
}

// A server URL typed by a person: http(s) only, https assumed. Returns the
// normalized URL string, or null.
function normalizeServerUrl(input) {
  let text = String(input || '').trim();
  if (!text) return null;
  if (!/^[a-z][a-z0-9+.-]*:\/\//i.test(text)) text = 'https://' + text;
  let url;
  try { url = new URL(text); } catch { return null; }
  if (url.protocol !== 'https:' && url.protocol !== 'http:') return null;
  if (!url.hostname || url.username || url.password) return null;
  url.hash = '';
  return url.href;
}

// "Open in desktop app" links (desktop.links in the client):
// boards://open?url=<http(s) address of a server's page>. Returns that
// address, or null for anything else. The OS hands such links to the app
// (the boards: protocol, electron-builder.yml `protocols`).
const LINK_PREFIX = 'boards://open';
function desktopLinkTarget(input) {
  const text = String(input || '');
  if (!text.toLowerCase().startsWith(LINK_PREFIX)) return null;
  let link;
  try { link = new URL(text); } catch { return null; }
  const target = normalizeServerUrl(link.searchParams.get('url'));
  return target && /^https?:\/\//i.test(link.searchParams.get('url') || '') ? target : null;
}

const desktopLinksIn = argv => argv.map(desktopLinkTarget).filter(Boolean);

// The origin of a URL (string or URL), comparable with APP_ORIGIN. Node's URL
// gives every non-web scheme the opaque origin "null", which would make
// boards://app pages look foreign; here such URLs get scheme://host.
function originOf(input) {
  let url;
  try { url = typeof input === 'string' ? new URL(input) : input; } catch { return null; }
  if (!url) return null;
  if (url.origin && url.origin !== 'null') return url.origin;
  return url.host ? `${url.protocol}//${url.host}` : null;
}

module.exports = {SCHEME, HOST, APP_ORIGIN, CSP, mimeType, resolveAppFile, boardsFilesIn, normalizeServerUrl, originOf,
  desktopLinkTarget, desktopLinksIn};
