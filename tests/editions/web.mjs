#!/usr/bin/env node
// The standalone web edition as a CDN serves it (docs/DISTRIBUTION.md):
// `npm run dist:web`, then this. A static server with only an SPA fallback
// (what `_redirects` asks of a host) serves dist/web; the app must boot in
// local mode, register its versioned service worker, keep a board, and open
// again offline. A build with --base is served under that path (and the
// rest of the origin answers 404, as another site's would).
//
//   node tests/editions/web.mjs [dist/web]
import {createServer} from 'node:http';
import {readFile, stat} from 'node:fs/promises';
import path from 'node:path';
import {assert, launchBrowser, step} from '../server/lib.mjs';

const ROOT = path.resolve(new URL('../..', import.meta.url).pathname);
const DIR = path.resolve(ROOT, process.argv[2] || 'dist/web');
const TYPES = {'.html': 'text/html', '.js': 'text/javascript', '.css': 'text/css', '.json': 'application/json',
  '.svg': 'image/svg+xml', '.png': 'image/png', '.woff2': 'font/woff2', '.woff': 'font/woff', '.boards': 'application/zip'};

const version = JSON.parse(await readFile(path.join(DIR, 'version.json'), 'utf8'));
const BASE = version.base || '';
const server = createServer(async (req, res) => {
  const url = new URL(req.url, 'http://x');
  if (BASE && url.pathname !== BASE && !url.pathname.startsWith(BASE + '/')) { res.writeHead(404).end(); return; }
  let file = path.join(DIR, decodeURIComponent(url.pathname.slice(BASE.length)));
  if (!file.startsWith(DIR)) { res.writeHead(403).end(); return; }
  const isFile = await stat(file).then(s => s.isFile(), () => false);
  // An app address (/<board>) gets index.html; a missing asset is a 404, as on a CDN.
  if (!isFile) {
    if (path.extname(url.pathname)) { res.writeHead(404).end(); return; }
    file = path.join(DIR, 'index.html');
  }
  res.writeHead(200, {'content-type': TYPES[path.extname(file)] || 'application/octet-stream',
    ...(file.endsWith('sw.js') && BASE ? {'service-worker-allowed': '/'} : {})});
  res.end(await readFile(file));
});
await new Promise(r => server.listen(0, '127.0.0.1', r));
const base = `http://127.0.0.1:${server.address().port}`;

const browser = await launchBrowser();
let failed = false;
try {
  const ctx = await browser.newContext({viewport: {width: 1300, height: 860}});
  const page = await ctx.newPage();
  const errors = [];
  page.on('pageerror', e => errors.push(e.message));
  const requests = [];
  page.on('request', r => requests.push(new URL(r.url()).pathname));

  await step('boots in local mode from the hashed bundle', async () => {
    await page.goto(base + BASE + '/');
    await page.waitForSelector('[data-wc="navbar"], nav, #root > *', {timeout: 30000});
    await page.waitForFunction(() => document.querySelector('#root')?.textContent.includes('My boards'), null, {timeout: 30000});
    assert.ok(requests.includes(version.main), `loads ${version.main}`);
    assert.equal(await page.locator('meta[name="boards-version"]').getAttribute('content'), version.version);
  });

  await step('the service worker controls the page with a versioned cache', async () => {
    await page.waitForFunction(() => navigator.serviceWorker.controller, null, {timeout: 15000});
    const caches = await page.evaluate(() => caches.keys());
    assert.ok(caches.some(c => c.startsWith(`boards-web-${version.version}-`)), `cache named after the build: ${caches}`);
  });

  await step('an app address falls back to index.html', async () => {
    const res = await page.request.get(base + BASE + '/some-board-slug');
    assert.equal(res.status(), 200);
    assert.ok((await res.text()).includes(version.main));
  });

  await step('opens offline after the first visit', async () => {
    await page.waitForTimeout(1500); // let the library save and the cache fill
    await ctx.setOffline(true);
    await page.reload();
    await page.waitForFunction(() => document.querySelector('#root')?.textContent.includes('My boards'), null, {timeout: 30000});
    await ctx.setOffline(false);
  });

  if (BASE) {
    await step('links and the address stay under the base', async () => {
      const hrefs = await page.locator('[id^=navbar] a[href]').evaluateAll(as => as.map(a => a.getAttribute('href')));
      assert.ok(hrefs.length && hrefs.every(h => h.startsWith(BASE + '/') || h.startsWith('#')), hrefs.join(' '));
      assert.ok(new URL(page.url()).pathname.startsWith(BASE + '/'), page.url());
    });
  }

  assert.deepEqual(errors, [], 'no page errors');
  console.log(`ok web edition ${version.version} (${version.main})`);
} catch (e) {
  failed = true;
  console.error('FAILED web edition:', e);
} finally {
  await browser.close();
  server.close();
}
process.exit(failed ? 1 : 0);
