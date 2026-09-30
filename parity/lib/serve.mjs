// Static SPA server used by the parity harness. Serves the first root that has the
// file; extensionless paths fall back to index.html so app routes resolve.
import http from 'node:http';
import {readFile, stat} from 'node:fs/promises';
import path from 'node:path';

const mime = {
  '.html': 'text/html', '.js': 'text/javascript', '.mjs': 'text/javascript', '.css': 'text/css',
  '.json': 'application/json', '.woff2': 'font/woff2', '.ttf': 'font/ttf', '.svg': 'image/svg+xml',
  '.png': 'image/png', '.webp': 'image/webp', '.map': 'application/json', '.wasm': 'application/wasm',
  '.dic': 'text/plain', '.aff': 'text/plain'
};

async function resolveFile(roots, pathname) {
  for (const root of roots) {
    const base = path.resolve(root);
    const file = path.resolve(base, '.' + decodeURIComponent(pathname));
    if (!file.startsWith(base + path.sep) && file !== base) continue;
    try { if ((await stat(file)).isFile()) return file; } catch {}
  }
  return null;
}

export async function serve({roots, port = 0}) {
  const requests = [];
  const server = http.createServer(async (req, res) => {
    const {pathname} = new URL(req.url, 'http://localhost');
    requests.push(pathname);
    if (pathname.startsWith('/local/') || pathname.startsWith('/api/')) return res.writeHead(404).end();
    let file = pathname === '/' ? null : await resolveFile(roots, pathname);
    if (!file && !path.extname(pathname)) file = await resolveFile(roots, '/index.html');
    if (!file) return res.writeHead(404).end();
    res.setHeader('Content-Type', mime[path.extname(file)] || 'application/octet-stream');
    res.setHeader('Cache-Control', 'no-store');
    res.end(await readFile(file));
  });
  await new Promise(resolve => server.listen(port, '127.0.0.1', resolve));
  return {url: `http://127.0.0.1:${server.address().port}`, requests, close: () => server.close()};
}
