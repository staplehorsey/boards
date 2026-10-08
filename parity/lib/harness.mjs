// Drives one scenario against one implementation and collects observations at
// each checkpoint. Both implementations expose the same window.__parity probe:
//   ready()     -> boolean, app finished booting
//   events      -> array of dispatched event ids (take() drains it)
//   document()  -> persisted library snapshot {format, selected, preferences, data, userData}
import {existsSync} from 'node:fs';
import {readFile} from 'node:fs/promises';
import path from 'node:path';
import {chromium} from 'playwright';
import {serve} from './serve.mjs';

export const ROOT = path.resolve(new URL('../..', import.meta.url).pathname);

export const TARGETS = {
  reference: {roots: ['dist']},
  // PARITY_SELF=1 plays the reference against itself to measure the noise floor.
  next: {roots: process.env.PARITY_SELF ? ['dist'] : ['target/next', 'src/html', 'public']}
};

export const VIEWPORT = {width: 1440, height: 1000};

export async function startTargets(names) {
  const servers = {};
  for (const name of names) servers[name] = await serve({roots: TARGETS[name].roots.map(r => path.join(ROOT, r))});
  return servers;
}

// Local Chrome on macOS; in cloud sessions the preinstalled Chromium.
const CHROMES = ['/Applications/Google Chrome.app/Contents/MacOS/Google Chrome', '/opt/pw-browsers/chromium'];

export async function launchBrowser() {
  return chromium.launch({
    executablePath: process.env.CHROME_PATH || CHROMES.find(p => existsSync(p)),
    headless: true,
    args: ['--font-render-hinting=none', '--disable-lcd-text', '--force-color-profile=srgb']
  });
}

// Runs before any page script: deterministic randomness and an optional fixture
// library injected as the localStorage recovery copy (both apps boot from it).
function initScript({fixture}) {
  let seed = 0x9e3779b9;
  Math.random = () => { seed ^= seed << 13; seed ^= seed >>> 17; seed ^= seed << 5; return (seed >>> 0) / 4294967296; };
  const hex = () => Math.floor(Math.random() * 16).toString(16);
  crypto.randomUUID = () => 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, c => (c === 'x' ? hex() : (8 + Math.floor(Math.random() * 4)).toString(16)));
  if (fixture && !sessionStorage.getItem('parity-fixture')) {
    localStorage.setItem('boards.document.v1', fixture);
    sessionStorage.setItem('parity-fixture', '1');
  }
}

// Serializes the whole body (portals render outside #root) as indented lines.
export function serializeDom() {
  const KEEP = /^(class|role|aria-[\w-]+|d|points|x|y|x1|y1|x2|y2|cx|cy|r|rx|ry|width|height|transform|viewBox|fill|stroke|stroke-width|stroke-dasharray|href|xlink:href|type|placeholder|contenteditable|title|tabindex|data-[\w-]+|src|alt|value|disabled|draggable|id|for|name|opacity|font-size|font-family|font-weight|font-style|text-anchor|dominant-baseline|style|spellcheck|autocomplete)$/;
  const num = s => s.replace(/-?\d+\.\d+/g, m => String(Math.round(parseFloat(m) * 100) / 100)).replace(/blob:[^"') ]+/g, '<blob>');
  const lines = [];
  const walk = (node, depth) => {
    if (node.nodeType === 3) {
      const text = node.textContent.replace(/\s+/g, ' ').trim();
      if (text) lines.push('  '.repeat(depth) + JSON.stringify(text));
      return;
    }
    if (node.nodeType !== 1) return;
    const tag = node.tagName.toLowerCase();
    if (tag === 'script' || tag === 'noscript' || tag === 'link' || tag === 'meta') return;
    const attrs = [...node.attributes].filter(a => KEEP.test(a.name)).map(a => `${a.name}=${JSON.stringify(num(a.value))}`).sort();
    lines.push('  '.repeat(depth) + tag + (attrs.length ? ' ' + attrs.join(' ') : ''));
    if (tag === 'style') return;
    for (const child of node.childNodes) walk(child, depth + 1);
  };
  walk(document.body, 0);
  return lines;
}

export async function settle(page, {quiet = 150, max = 4000} = {}) {
  const start = Date.now();
  let last = -1;
  while (Date.now() - start < max) {
    const count = await page.evaluate(() => new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(() => resolve(window.__parity?.events.length ?? 0)))));
    if (count === last) break;
    last = count;
    await page.waitForTimeout(quiet);
  }
}

export async function runScenario({browser, target, baseUrl, scenario, fixtures}) {
  const fixture = scenario.fixture ? await readFile(path.join(fixtures, scenario.fixture + '.json'), 'utf8') : null;
  const context = await browser.newContext({viewport: VIEWPORT, deviceScaleFactor: 1, reducedMotion: 'reduce', permissions: ['clipboard-read', 'clipboard-write']});
  await context.addInitScript(initScript, {fixture});
  const page = await context.newPage();
  page.setDefaultTimeout(Number(process.env.PARITY_TIMEOUT) || 10000);
  const errors = [];
  page.on('pageerror', e => errors.push(e.message));
  const checkpoints = [];
  const checkpoint = async (name, {png = true, dom = true, doc = true} = {}) => {
    await settle(page);
    if (process.env.PARITY_DOC_ONLY) { png = false; dom = false; }
    const observation = {name, errors: errors.splice(0)};
    observation.events = await page.evaluate(() => window.__parity?.take() ?? []);
    if (dom) observation.dom = await page.evaluate(serializeDom);
    if (doc) observation.doc = await page.evaluate(() => window.__parity?.document?.() ?? null);
    if (png) observation.png = await page.screenshot({animations: 'disabled', caret: 'hide'});
    checkpoints.push(observation);
  };
  let failure = null;
  try {
    await page.goto(baseUrl + (scenario.path || '/') + (scenario.path?.includes('?') ? '&' : '?') + 'parity=1');
    await page.waitForFunction(() => window.__parity?.ready?.(), null, {timeout: 20000});
    await settle(page);
    await scenario.run({page, checkpoint, settle: () => settle(page), target});
  } catch (error) {
    failure = String(error?.message || error).split('\n')[0];
    try { await checkpoint('failure'); } catch {}
  }
  await context.close();
  return {failure, checkpoints, errors};
}
