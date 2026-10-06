// Shared pieces of the performance benchmarks: a headless browser on the built
// app (target/next, local mode) with a board of many notes and connectors.
//
//   npm run next:build && node tests/perf/bench.mjs
import path from 'node:path';
import {startTargets, launchBrowser, ROOT} from '../../parity/lib/harness.mjs';
import {readFile} from 'node:fs/promises';

export const FIXTURE = path.join(ROOT, 'parity/fixtures/basic.json');

export async function start() {
  const servers = await startTargets(['next']);
  const browser = await launchBrowser();
  return {browser, url: servers.next.url, close: async () => { await browser.close(); servers.next.close?.(); }};
}

// A page on the fixture board, with `notes` sticky notes in a grid (copies of
// the fixture's sticky), the view fitted to them. Returns {page, screen} where
// screen(boardX, boardY) is the window position of a board point.
export async function openBoard({browser, url}, {notes = 100, columns = 20, zoom = 0.25} = {}) {
  const fixture = await readFile(FIXTURE, 'utf8');
  const context = await browser.newContext({viewport: {width: 1440, height: 1000}, deviceScaleFactor: 1});
  await context.addInitScript(fx => {
    if (!sessionStorage.getItem('perf-fixture')) {
      localStorage.setItem('boards.document.v1', fx);
      sessionStorage.setItem('perf-fixture', '1');
    }
  }, fixture);
  const page = await context.newPage();
  page.on('pageerror', e => console.log('pageerror', e.message, process.env.PERF_DEBUG ? e.stack?.split('\n').slice(0, 6).join(' / ') : ''));
  page.on('console', m => ['error', 'warning'].includes(m.type()) && process.env.PERF_DEBUG && console.log('console', m.text().slice(0, 200)));
  await page.goto(url + '/?parity=1');
  await page.waitForFunction(() => window.__parity?.ready?.(), null, {timeout: 30000});
  await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
  await page.evaluate(({notes, columns}) => {
    const c = $CLJS.cljs.core, kw = (n, ns) => ns ? c.keyword(ns, n) : c.keyword(n);
    const db0 = c.deref($CLJS.uni.flow.app_db);
    const board = c.get(db0, kw('selected-item-id', 'items.state.select'));
    const items = c.get_in(db0, c.vector(kw('items'), board, kw('woc'), kw('items')));
    const sticky = c.first(c.filter(i => c._EQ_(c.get_in(i, c.vector(kw('data'), kw('object-type'))), kw('simple-note')), c.vals(items)));
    const opts = c.array_map(kw('keywordize-keys'), true);
    const rect = c.get_in(sticky, c.vector(kw('data'), kw('rect')));
    for (let i = 0; i < notes; i++) {
      const dx = 100 + (i % columns) * 260 - c.get(rect, kw('x')), dy = 100 + Math.floor(i / columns) * 260 - c.get(rect, kw('y'));
      const moved = $CLJS.board.object.model.move.translate_object.call(null, c.assoc(sticky, kw("item-id"), c.random_uuid()), c.js__GT_clj({x: dx, y: dy}, opts));
      $CLJS.uni.flow.dispatch_sync(kw('update-object', 'board.object.state.upd'), moved);
    }
  }, {notes, columns});
  await page.waitForTimeout(1500);
  // The view: `zoom`, with the board's origin at the canvas's top left.
  await page.evaluate(zoom => {
    const c = $CLJS.cljs.core, kw = (n, ns) => ns ? c.keyword(ns, n) : c.keyword(n);
    const db = c.deref($CLJS.uni.flow.app_db);
    const board = c.get(db, kw('selected-item-id', 'items.state.select'));
    const id = c.first($CLJS.uni.flow.sub(db, kw('viewport-keys', 'board.viewport-data.state'), board));
    const vk = c.array_map(kw('file-id'), board, kw('viewport-id'), id, kw('embed?'), false);
    window.__vk = vk;
    $CLJS.uni.flow.dispatch_sync(kw('set-zoom', 'board.viewport.state'), vk, 1 / zoom);
    $CLJS.uni.flow.dispatch_sync(kw('set-offset', 'board.viewport.state'), vk, c.js__GT_clj({x: 0, y: 0}, c.array_map(kw('keywordize-keys'), true)));
  }, zoom);
  await page.waitForTimeout(1500);
  // Window position of a board point.
  const screen = (x, y) => page.evaluate(([x, y]) => {
    const c = $CLJS.cljs.core, kw = (n, ns) => ns ? c.keyword(ns, n) : c.keyword(n);
    const p = $CLJS.uni.flow.sub(c.deref($CLJS.uni.flow.app_db), kw('board->window-pos', 'board.viewport.state'), window.__vk,
                                 c.js__GT_clj({x, y}, c.array_map(kw('keywordize-keys'), true)));
    return {x: c.get(p, kw('x')), y: c.get(p, kw('y'))};
  }, [x, y]);
  return {page, context, screen};
}

// Resolves after two animation frames: the frame the work was done in has been
// produced.
export const frames = page => page.evaluate(() => new Promise(r => requestAnimationFrame(() => requestAnimationFrame(r))));

export async function timed(page, action) {
  const t0 = Date.now();
  await action();
  await frames(page);
  return Date.now() - t0;
}

export const median = xs => [...xs].sort((a, b) => a - b)[Math.floor(xs.length / 2)];
export const mean = xs => xs.reduce((a, b) => a + b, 0) / xs.length;
