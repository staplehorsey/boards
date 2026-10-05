// Drives the reference app with human input and prints what changed in the
// saved document, to discover behaviors worth covering with a scenario.
//   node parity/explore.mjs <script.mjs>   (script exports default async ({page, dump, tool, drag}))
import {chromium} from 'playwright';
import path from 'node:path';
import {serve} from './lib/serve.mjs';
import {launchBrowser, ROOT} from './lib/harness.mjs';
import {tool, drag} from './lib/ui.mjs';
import transit from 'transit-js';

const target = process.env.TARGET || 'reference';
const roots = target === 'reference' ? ['dist'] : ['target/next', 'src/html', 'public'];
const srv = await serve({roots: roots.map(r => path.join(ROOT, r))});
const browser = await launchBrowser();
const ctx = await browser.newContext({viewport: {width: 1440, height: 1000}, deviceScaleFactor: 1, permissions: ['clipboard-read', 'clipboard-write']});
const page = await ctx.newPage();
page.on('pageerror', e => console.log('PAGEERROR', e.message));
await page.goto(srv.url + '/?parity=1');
await page.waitForFunction(() => window.__parity?.ready?.(), null, {timeout: 30000});
await page.waitForTimeout(1000);
await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});

// Objects of the selected board: type, rect, order, parent, text.
const reader = transit.reader('json', {handlers: {DateTime: v => v, paper: v => '<path>'}});
const plain = v => {
  if (transit.isMap(v)) { const o = {}; v.forEach((val, k) => { o[transit.isKeyword(k) ? k.name() : String(k)] = plain(val); }); return o; }
  if (transit.isKeyword(v)) return ':' + v.name();
  if (transit.isUUID(v)) return String(v).slice(0, 8);
  if (Array.isArray(v)) return v.map(plain);
  return v;
};
const texts = c => JSON.stringify(c ?? '').match(/"text":"[^"]*"/g)?.join(' ') ?? '';
async function objects() {
  const doc = await page.evaluate(() => window.__parity.document());
  return plain(reader.read(doc.data)).filter(i => i['item-type'] === ':object');
}
async function dump(label) {
  const doc = await page.evaluate(() => window.__parity.document());
  const items = plain(reader.read(doc.data));
  console.log(`--- ${label}`);
  for (const it of items.filter(i => i['item-type'] === ':object')) {
    const d = it.data;
    console.log(it['item-id'], d['object-type'], JSON.stringify(d.rect ?? d['text-rect']), 'order', JSON.stringify(d.order),
                'parent', d['parent-object-id'] ?? '-', d['shape-type'] ?? '', texts(d.content), it.deleted ? 'DELETED' : '');
  }
}
const script = (await import(path.resolve(process.argv[2]))).default;
await script({page, dump, objects, tool: name => tool(page, name), drag: (a, b) => drag(page, a, b)});
await browser.close(); srv.close(); process.exit(0);
