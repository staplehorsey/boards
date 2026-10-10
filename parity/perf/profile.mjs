#!/usr/bin/env node
// CPU profile of one interaction case (see interactions.mjs): the functions
// with the most self time, and the heaviest call paths.
//
//   node parity/perf/profile.mjs drag20 [--target next|reference] [--top 40] [--release]
import {startTargets, launchBrowser, settle, VIEWPORT, ROOT} from '../lib/harness.mjs';
import {serve} from '../lib/serve.mjs';
import path from 'node:path';
import {stickyFixture} from './fixture.mjs';
import {instrument, cdpFor, dragPath, wheel, typeText, sleep} from './measure.mjs';

const args = process.argv.slice(2);
const option = (name, dflt) => { const i = args.indexOf('--' + name); return i >= 0 ? args[i + 1] : dflt; };
const name = args[0];
const target = option('target', 'next');
const top = Number(option('top', 40));
const N = 200, SCALE = 0.5, X0 = 200, Y0 = 200, TOP = 48;
const win = ({x, y, width, height}) => ({x: x * SCALE, y: y * SCALE + TOP, width: width * SCALE, height: height * SCALE});
const center = r => ({x: r.x + r.width / 2, y: r.y + r.height / 2});

const servers = args.includes('--release')
  ? {next: await serve({roots: ['target/release-perf', 'src/html', 'public'].map(r => path.join(ROOT, r))})}
  : await startTargets([target]);
const browser = await launchBrowser();
const {fixture, layout} = stickyFixture(N, {x0: X0, y0: Y0});
const ctx = await browser.newContext({viewport: VIEWPORT, deviceScaleFactor: 1});
await ctx.addInitScript(f => {
  if (!sessionStorage.getItem('perf-fixture')) { localStorage.setItem('boards.document.v1', f); sessionStorage.setItem('perf-fixture', '1'); }
}, fixture);
await ctx.addInitScript(instrument);
const page = await ctx.newPage();
page.on('pageerror', e => console.log('pageerror', e.message));
await page.goto(servers[target].url + '/?parity=1');
await page.waitForFunction(() => window.__parity?.ready?.(), null, {timeout: 60000});
await settle(page);
await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
await settle(page);
await sleep(4000);
const cdp = await cdpFor(page);
const note = i => win(layout[i]);
// Prepare.
if (name === 'drag20') {
  const last = note(19);
  await page.mouse.move(note(0).x - 20, note(0).y - 20);
  await page.mouse.down();
  await page.mouse.move(last.x + last.width + 5, last.y + last.height + 5, {steps: 8});
  await page.mouse.up();
  await settle(page);
}
if (name === 'drag200') { await page.keyboard.press('ControlOrMeta+a'); await settle(page); }
if (name === 'type-doc') {
  await page.getByRole('button', {name: 'Open sidebar', exact: true}).click().catch(() => {});
  await settle(page);
  await page.locator('[aria-label="Create new..."]').first().click({force: true});
  await settle(page);
  await page.getByText('Doc', {exact: true}).first().click();
  await settle(page);
  await sleep(1000);
  await page.keyboard.type('Title');
  await page.keyboard.press('Enter');
  await settle(page);
}
if (name === 'zoom-after-edit') {
  await page.mouse.dblclick(note(0).x + 30, note(0).y + 60);
  await settle(page);
  await sleep(400);
  await page.keyboard.type('abc');
  await page.keyboard.press('Escape');
  await page.mouse.click(1300, 900);
  await settle(page);
  await sleep(500);
}
if (name === 'type-sticky') {
  await page.mouse.dblclick(note(0).x + 30, note(0).y + 60);
  await settle(page);
  await sleep(400);
}
// Counts each component's renders (a development build's reagent).
const countRenders = () => page.evaluate(() => {
  const C = $CLJS.reagent.impl.component;
  window.__renders = {};
  window.__owners = [];
  const count = c => {
    const n = C.component_name(c) || '?';
    window.__renders[n] = (window.__renders[n] || 0) + 1;
    if (window.__ownersFor === n && window.__owners.length < 2) {
      const chain = [];
      for (let f = c?._reactInternals; f && chain.length < 40; f = f.return) {
        const t = f.type;
        const name = typeof t === 'string' ? t : (t?.displayName || t?.name || '');
        if (name && typeof t !== 'string') chain.push(name);
      }
      window.__owners.push(chain.join(' < '));
    }
  };
  const doRender = C.do_render, fnRender = C.functional_do_render;
  window.__renderMs = {};
  const timed = (c, f) => { const t = performance.now(); try { return f(); } finally { const n = C.component_name(c) || '?'; window.__renderMs[n] = (window.__renderMs[n] || 0) + performance.now() - t; } };
  C.do_render = (c, compiler) => { count(c); return timed(c, () => doRender(c, compiler)); };
  C.functional_do_render = (compiler, c) => { count(c); return timed(c, () => fnRender(compiler, c)); };
});
if (args.includes('--renders')) await countRenders();
if (option('owners-for')) await page.evaluate(n => { window.__ownersFor = n; }, option('owners-for'));
// Each subscription's computations (and their time) and changes (when its
// value is not = to the last, the components reading it render again).
const countSubs = () => page.evaluate(() => {
  const c = $CLJS.cljs.core, cache = $CLJS.re_frame.subs.query__GT_reaction;
  window.__subs = {};
  window.__stacks = [];
  Error.stackTraceLimit = 60;
  const seen = new WeakSet();
  const wrap = (k, r) => {
    if (seen.has(r)) return;
    seen.add(r);
    const id = c.str(c.get(c.first(k), c.keyword('re-frame', 'q')));
    const stat = window.__subs[id] ??= {runs: 0, ms: 0, changes: 0};
    const f = r.f;
    // (No watch on the reaction: a watcher would keep it alive after its views let it go.)
    let last, first = true;
    r.f = function (...a) {
      const t = performance.now();
      if (window.__stackFor === id && window.__stacks.length < 3) window.__stacks.push(new Error().stack);
      let v;
      try { v = f.apply(this, a); return v; } finally {
        stat.runs++; stat.ms += performance.now() - t;
        if (!first && !c._EQ_(v, last)) stat.changes++;
        first = false; last = v;
      }
    };
  };
  const all = () => c.run_BANG_(e => wrap(c.key(e), c.val(e)), c.deref(cache));
  all();
  c.add_watch(cache, c.keyword('perf-count'), () => all());
});
if (args.includes('--subs')) await countSubs();
if (option('stack-for')) await page.evaluate(id => { window.__stackFor = id; }, option('stack-for'));
await cdp.send('Profiler.enable');
await cdp.send('Profiler.setSamplingInterval', {interval: 200});
let t0 = Date.now(), profile;
let summary = {};
// Only the moves of a drag are profiled, not the press or the drop.
const reset = () => page.evaluate(() => { window.__stacks = []; window.__owners = []; for (const v of Object.values(window.__subs || {})) Object.assign(v, {runs: 0, ms: 0, changes: 0});
                                          for (const k of Object.keys(window.__renders || {})) window.__renders[k] = 0; window.__renderMs = {}; });
const state = () => page.evaluate(() => {
  window.__rxAlign = 0;
  { const c = $CLJS.cljs.core; c.run_BANG_(e => { if (c.str(c.get(c.first(c.key(e)), c.keyword('re-frame', 'q'))).endsWith('alignment-rect')) window.__rxAlign++; }, c.deref($CLJS.re_frame.subs.query__GT_reaction)); }
  if (!window.__barAdds) {
    window.__barAdds = 0;
    new MutationObserver(ms => { for (const m of ms) for (const n of m.addedNodes) if (n.nodeType === 1 && (n.matches('[data-wc=contextbar]') || n.querySelector('[data-wc=contextbar]'))) window.__barAdds++; })
      .observe(document.body, {childList: true, subtree: true});
  }
  const c = $CLJS.cljs.core, db = c.deref($CLJS.uni.flow.app_db);
  return {contextbar: document.querySelectorAll('[data-wc=contextbar]').length, barAdds: window.__barAdds, alignRx: window.__rxAlign,
          moving: c.get(db, c.keyword('board.object.state.moving', 'fast-move')) != null};
});
const o = {trace: false, wait: 2500, around: async f => { console.log('before moves', JSON.stringify(await state())); await reset(); await cdp.send('Profiler.start'); t0 = Date.now(); const r = await f(); profile = (await cdp.send('Profiler.stop')).profile; console.log('after moves', JSON.stringify(await state())); return r; }};
if (!name.startsWith('drag')) await cdp.send('Profiler.start');
if (name.startsWith('drag')) summary = await dragPath(page, cdp, center(note(0)), {x: center(note(0)).x + 400, y: center(note(0)).y + 300}, o);
else if (name === 'pan') summary = await wheel(page, cdp, {x: 700, y: 500}, {dy: 8, dx: 3, ...o});
else if (name.startsWith('zoom')) summary = await wheel(page, cdp, {x: 700, y: 500}, {dy: -3, modifiers: 2, ...o});
else if (name === 'type-sticky') summary = await typeText(page, cdp, ' the quick brown fox jumps over the lazy dog', o);
else if (name === 'type-doc') summary = await typeText(page, cdp, 'the quick brown fox jumps over the lazy dog, again and again', o);
else await sleep(2000);
console.log(JSON.stringify(summary));
if (!name.startsWith('drag')) profile = (await cdp.send('Profiler.stop')).profile;
const elapsed = Date.now() - t0;

// Self time per function, and total (inclusive) time per function.
const byId = new Map(profile.nodes.map(n => [n.id, n]));
const parent = new Map();
for (const n of profile.nodes) for (const c of n.children || []) parent.set(c, n.id);
const self = new Map(), total = new Map();
const dt = profile.timeDeltas;
const label = n => `${n.callFrame.functionName || '(anon)'} ${path.basename(n.callFrame.url || '')}:${n.callFrame.lineNumber + 1}`;
for (let i = 0; i < profile.samples.length; i++) {
  const ms = (dt[i + 1] ?? 0) / 1000;
  let n = byId.get(profile.samples[i]);
  self.set(label(n), (self.get(label(n)) || 0) + ms);
  const seen = new Set();
  for (let id = n.id; id !== undefined; id = parent.get(id)) {
    const l = label(byId.get(id));
    if (seen.has(l)) continue;
    seen.add(l);
    total.set(l, (total.get(l) || 0) + ms);
  }
}
// --callers <function name>: the app functions above that function's samples (nearest first).
if (option('callers')) {
  const want = option('callers'), callers = new Map();
  for (let i = 0; i < profile.samples.length; i++) {
    const ms = (dt[i + 1] ?? 0) / 1000;
    const n = byId.get(profile.samples[i]);
    if (!label(n).startsWith(want + ' ')) continue;
    const chain = [];
    for (let id = parent.get(n.id); id !== undefined && chain.length < 4; id = parent.get(id)) {
      const l = label(byId.get(id));
      if (/^[a-z]+\$[a-z_]+\$/.test(l) && !/^(reagent|cljs)\$/.test(l)) chain.push(l.split(' ')[0]);
    }
    const k = chain.join(' < ') || '?';
    callers.set(k, (callers.get(k) || 0) + ms);
  }
  console.log(`--- callers of ${want}`);
  for (const [k, v] of [...callers.entries()].sort((a, b) => b[1] - a[1]).slice(0, 25)) console.log(v.toFixed(1).padStart(8), k);
}
const sum = [...self.entries()].filter(([l]) => !/^\((idle|program|garbage collector)\)/.test(l)).reduce((s, [, v]) => s + v, 0);
console.log(`${target} ${name}: ${Math.round(sum)} ms of JS in ${elapsed} ms (program/GC/idle left out)`);
// Where the time goes: the event queue (handlers), the reactive flush and the renders
// (reagent's batched rendering in an animation frame), the canvas.
const roots = {handlers: /^uni\$flow\$flush_BANG_ /, 'renders (reagent batch)': /^reagent\$impl\$batching\$run_queues |^G__\d+ reagent\.impl\.batching/,
               '  reactions (ratom flush)': /^reagent\$ratom\$flush_BANG_ /, '  react render+commit': /^reagent\$impl\$batching\$run_queue /,
               '  canvas facets': /^board\$canvas\$facet/, 'canvas frame': /^onFrame\$\$module\$red\$canvas\$renderer /, 'pointer events': /^board\$canvas\$pointer\$views\$on_mouse_move |^board\$canvas\$views\$overlay\$on_mouse_move/};
for (const [name, re] of Object.entries(roots)) {
  const ms = Math.max(0, ...[...total.entries()].filter(([l]) => re.test(l)).map(([, v]) => v));
  console.log(`${name.padEnd(26)} ${ms.toFixed(0).padStart(6)} ms  ${(ms / Math.max(1, summary.events || 1)).toFixed(1)} ms per event`);
}
console.log('--- self');
for (const [l, v] of [...self.entries()].sort((a, b) => b[1] - a[1]).slice(0, top)) console.log(v.toFixed(1).padStart(8), l);
console.log('--- total');
for (const [l, v] of [...total.entries()].sort((a, b) => b[1] - a[1]).slice(0, top * 2)) console.log(v.toFixed(1).padStart(8), l);
if (args.includes('--renders')) {
  const renders = await page.evaluate(() => window.__renders);
  console.log('--- renders');
  if (option('owners-for')) console.log((await page.evaluate(() => window.__owners)).join('\n'));
  const ms = await page.evaluate(() => window.__renderMs);
  console.log('--- render time by component (ms, nested renders counted in each)');
  for (const [n, v] of Object.entries(ms).sort((a, b) => b[1] - a[1]).slice(0, 15)) console.log(v.toFixed(1).padStart(8), n);
  for (const [n, c] of Object.entries(renders).sort((a, b) => b[1] - a[1]).slice(0, top)) console.log(String(c).padStart(8), n);
}
if (args.includes('--subs')) {
  const subs = await page.evaluate(() => window.__subs);
  console.log('--- subscriptions by time (runs, changes)');
  for (const [n, v] of Object.entries(subs).sort((a, b) => b[1].ms - a[1].ms).slice(0, top)) console.log(v.ms.toFixed(1).padStart(8), String(v.runs).padStart(5), String(v.changes).padStart(5), n);
  if (option('stack-for')) console.log((await page.evaluate(() => window.__stacks)).join('\n----\n'));
  if (option('watchers-of')) console.log(await page.evaluate(id => {
    const c = $CLJS.cljs.core, out = [];
    c.run_BANG_(e => {
      const qid = c.str(c.get(c.first(c.key(e)), c.keyword('re-frame', 'q')));
      if (qid !== id || out.length > 3) return;
      const r = c.val(e);
      c.run_BANG_(w => {
        const k = c.key(w);
        let desc = k;
        if (k && k.f) desc = 'reaction: ' + String(k.f).slice(0, 400);
        else if (k && k.constructor) desc = k.constructor.name + ' ' + String(k).slice(0, 200);
        out.push(desc);
      }, r.watches);
    }, c.deref($CLJS.re_frame.subs.query__GT_reaction));
    return out.join('\n');
  }, option('watchers-of')));
  console.log('--- subscriptions by changes');
  for (const [n, v] of Object.entries(subs).sort((a, b) => b[1].changes - a[1].changes).slice(0, top)) console.log(v.ms.toFixed(1).padStart(8), String(v.runs).padStart(5), String(v.changes).padStart(5), n);
}
console.log('--- total, app functions');
for (const [l, v] of [...total.entries()].filter(([l]) => /^(board|items|app|uni|editor|common|red|page|theme|geom|navbar|multipage)\$/.test(l)).sort((a, b) => b[1] - a[1]).slice(0, top * 2)) console.log(v.toFixed(1).padStart(8), l);
await browser.close();
for (const s of Object.values(servers)) s.close?.();
