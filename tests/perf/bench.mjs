// A small headless benchmark of the paths users feel: dragging many notes, a
// pan, typing in a note on a big board, and selecting all. Reports
// milliseconds per mouse move, per pan frame, per keystroke and for the
// select-all, so regressions show.
//
//   npm run next:build && node tests/perf/bench.mjs [notes=150] [--profile]
//
// With --profile each benchmark also prints the heaviest functions of a CPU
// profile (Chrome DevTools Profiler through CDP).
import {start, openBoard, timed, median, mean, frames} from './lib.mjs';

const notes = Number(process.argv.find(a => /^\d+$/.test(a))) || 150;
const profile = process.argv.includes('--profile');
const env = await start();
const results = {};

async function withProfile(page, label, fn) {
  if (!profile) return fn();
  const cdp = await page.context().newCDPSession(page);
  await cdp.send('Profiler.enable');
  await cdp.send('Profiler.setSamplingInterval', {interval: 200});
  await cdp.send('Profiler.start');
  const out = await fn();
  const {profile: p} = await cdp.send('Profiler.stop');
  const self = new Map();
  const byId = new Map(p.nodes.map(n => [n.id, n]));
  const dt = p.timeDeltas;
  p.samples.forEach((id, i) => {
    const n = byId.get(id), cf = n.callFrame;
    const key = `${cf.functionName || '(anonymous)'} ${cf.url.split('/').pop()}:${cf.lineNumber}`;
    self.set(key, (self.get(key) ?? 0) + (dt[i] ?? 0) / 1000);
  });
  // Total time per function (self and callees; recursive calls counted once).
  const parent = new Map();
  for (const n of p.nodes) for (const c of n.children ?? []) parent.set(c, n.id);
  const keyOf = n => `${n.callFrame.functionName || '(anonymous)'} ${n.callFrame.url.split('/').pop()}:${n.callFrame.lineNumber}`;
  const total = new Map();
  p.samples.forEach((id, i) => {
    const seen = new Set();
    for (let at = id; at !== undefined; at = parent.get(at)) {
      const k = keyOf(byId.get(at));
      if (!seen.has(k)) { seen.add(k); total.set(k, (total.get(k) ?? 0) + (dt[i] ?? 0) / 1000); }
    }
  });
  console.log(`  profile of ${label}, total time ms (app functions):`);
  for (const [k, v] of [...total].filter(([k]) => /board\.|items\.|uni\.flow|uni\.core|red\./.test(k) && !/module\$node_modules/.test(k)).sort((a, b) => b[1] - a[1]).slice(0, 14)) console.log(`    ${v.toFixed(0).padStart(6)}  ${k}`);
  // Total time per file (namespace): which parts of the app the time goes to.
  const files = new Map();
  p.samples.forEach((id, i) => {
    const seen = new Set();
    for (let at = id; at !== undefined; at = parent.get(at)) {
      const file = byId.get(at).callFrame.url.split('/').pop().replace(/\.js$/, '');
      if (/^(board|items|app|local|theme|file|undo|workspace|account|common)\./.test(file) && !seen.has(file)) {
        seen.add(file);
        files.set(file, (files.get(file) ?? 0) + (dt[i] ?? 0) / 1000);
      }
    }
  });
  console.log(`  profile of ${label}, total time ms by namespace:`);
  for (const [k, v] of [...files].sort((a, b) => b[1] - a[1]).slice(0, 12)) console.log(`    ${v.toFixed(0).padStart(6)}  ${k}`);
  console.log(`  profile of ${label}, self time ms:`);
  for (const [k, v] of [...self].sort((a, b) => b[1] - a[1]).slice(0, 14)) console.log(`    ${v.toFixed(0).padStart(6)}  ${k}`);
  return out;
}

const grid = Math.ceil(Math.sqrt(notes * 1.6));
const board = () => openBoard(env, {notes, columns: grid, zoom: grid * 260 > 5200 ? 0.125 : 0.25});

// Dragging every note: ms per mouse move, until the frame is produced.
{
  const {page, screen} = await board();
  await page.mouse.click(1300, 900);
  await page.keyboard.press('ControlOrMeta+a');
  await page.waitForTimeout(500);
  const from = await screen(100 + 4 * 260 + 130, 100 + 3 * 260 + 130);
  await page.mouse.move(from.x, from.y);
  await page.waitForTimeout(300);
  await page.mouse.move(from.x + 1, from.y + 1);
  await page.waitForTimeout(300);
  await page.mouse.down();
  const times = [];
  await withProfile(page, 'dragging all notes', async () => {
    for (let i = 1; i <= 20; i++) times.push(await timed(page, () => page.mouse.move(from.x + i * 6, from.y + i * 3)));
  });
  // The drag must really be a move of every note (a fast move over 100).
  const moving = await page.evaluate(() => {
    const c = $CLJS.cljs.core, m = c.get(c.deref($CLJS.uni.flow.app_db), c.keyword('board.object.state.moving', 'fast-move'));
    return m ? c.count(c.get(m, c.keyword('all-ids'))) : 0;
  });
  if (moving < Math.min(notes, 30)) throw new Error(`the drag moved ${moving} objects, not ${notes}`);
  await page.mouse.up();
  results[`drag ${notes} notes, ms per move`] = median(times);
  await page.context().close();
}

// Panning: ms per frame of a drag on the empty canvas with the pan tool's shortcut (space).
{
  const {page} = await board();
  await page.mouse.move(1300, 900);
  await page.keyboard.down('Space');
  await page.mouse.down();
  const times = [];
  await withProfile(page, 'panning', async () => {
    for (let i = 1; i <= 20; i++) times.push(await timed(page, () => page.mouse.move(1300 - i * 20, 900 - i * 10)));
  });
  await page.mouse.up();
  await page.keyboard.up('Space');
  results[`pan over ${notes} notes, ms per frame`] = median(times);
  await page.context().close();
}

// Select all.
{
  const {page} = await board();
  await page.mouse.click(1300, 900);
  const ms = await withProfile(page, 'select all', () => timed(page, () => page.keyboard.press('ControlOrMeta+a')));
  results[`select all of ${notes} notes, ms`] = ms;
  await page.context().close();
}

// Typing in a note on the big board.
{
  const {page, screen} = await board();
  const at = await screen(100 + 4 * 260 + 130, 100 + 3 * 260 + 130);
  await page.mouse.dblclick(at.x, at.y);
  await page.waitForTimeout(800);
  const times = [];
  await withProfile(page, 'typing', async () => {
    for (const ch of 'benchmark typing') times.push(await timed(page, () => page.keyboard.type(ch)));
  });
  results[`typing on a board of ${notes} notes, ms per key`] = median(times);
  await page.context().close();
}

// A hub note with connectors to many others: dragging the hub re-routes them all.
try {
  const links = 30;
  const {page, screen} = await openBoard(env, {notes: 60, columns: 10, zoom: 0.25});
  const note = i => ({x: 100 + (i % 10) * 260, y: 100 + Math.floor(i / 10) * 260});
  await page.locator('[aria-description="Connector"]').first().click();
  for (let i = 1; i <= links; i++) {
    const a = note(0), b = note(i);
    const from = await screen(a.x + 240, a.y + 120), to = await screen(b.x + 20, b.y + 120);
    await page.mouse.move(from.x, from.y);
    await page.mouse.down();
    await page.mouse.move(to.x, to.y, {steps: 3});
    await page.mouse.up();
    await page.waitForTimeout(100);
    await page.keyboard.press('Escape');
    await page.locator('[aria-description="Connector"]').first().click();
  }
  await page.keyboard.press('Escape');
  const made = await page.evaluate(() => {
    const c = $CLJS.cljs.core, kw = n => c.keyword(n), db = c.deref($CLJS.uni.flow.app_db);
    const board = c.get(db, c.keyword('items.state.select', 'selected-item-id'));
    return c.count(c.filter(o => c._EQ_(c.get_in(o, c.vector(kw('data'), kw('object-type'))), kw('connector')), c.vals(c.get_in(db, c.vector(kw('items'), board, kw('woc'), kw('items'))))));
  });
  results['connectors made for the hub test'] = made;
  const hub = await screen(note(0).x + 120, note(0).y + 120);
  await page.mouse.click(1300, 900);
  await page.mouse.move(hub.x, hub.y);
  await page.waitForTimeout(300);
  await page.mouse.move(hub.x + 1, hub.y + 1);
  await page.waitForTimeout(300);
  await page.mouse.down();
  const times = [];
  await withProfile(page, 'dragging a hub with connectors', async () => {
    for (let i = 1; i <= 20; i++) times.push(await timed(page, () => page.mouse.move(hub.x + i * 4, hub.y + i * 6)));
  });
  await page.mouse.up();
  results[`drag a note with ${made} connectors, ms per move`] = median(times);
  await page.context().close();
} catch (e) {
  console.log('(the connector benchmark was skipped:', String(e.message).split('\n')[0] + ')');
}

console.log(JSON.stringify(results, null, 2));
await env.close();
process.exit(0);
