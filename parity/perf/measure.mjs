// Interaction smoothness, measured in the page while input arrives at a
// steady rate, as from a person's hand:
//
// - frames: the time between animation frames while the interaction runs
//   (60 fps is ~16.7 ms; a frame over 32 ms is a visible stutter);
// - long tasks: main-thread tasks over 50 ms (PerformanceObserver);
// - input to paint: from an input event's timestamp to the end of the first
//   frame drawn after the app has handled it (the app handles input in a task
//   queued after the event, and draws in an animation frame).
//
// Input goes through the DevTools protocol (Input.dispatch*), one event every
// `interval` ms without waiting for the page, so a busy page sees events
// coalesce as it would under a real pointer.
//
// Used by parity/perf/interactions.mjs (the report) and the port-only
// scenario parity/port-only/700-interaction-budget.mjs (the budget check).

// Runs in the page before the app.
export function instrument() {
  const state = {on: false, frames: [], long: [], lat: [], loaf: []};
  const port = new MessageChannel();
  const queue = [];
  port.port1.onmessage = () => queue.shift()?.();
  const later = f => { queue.push(f); port.port2.postMessage(0); };
  // An event's latency: two task hops (the app's own queued handling runs
  // first), then the next frame, then a task after that frame is drawn.
  const track = e => {
    if (!state.on) return;
    const t0 = e.timeStamp;
    later(() => later(() => requestAnimationFrame(() => later(() => state.on && state.lat.push(performance.now() - t0)))));
  };
  for (const type of ['mousemove', 'wheel', 'keydown', 'beforeinput', 'mousedown', 'mouseup'])
    addEventListener(type, track, {passive: true});
  const loop = t => { if (state.on) { state.frames.push(t); requestAnimationFrame(loop); } };
  try {
    new PerformanceObserver(list => { if (state.on) for (const e of list.getEntries()) state.long.push(e.duration); })
      .observe({type: 'longtask'});
  } catch {}
  try {
    new PerformanceObserver(list => { if (state.on) for (const e of list.getEntries()) state.loaf.push(e.duration); })
      .observe({type: 'long-animation-frame'});
  } catch {}
  // The work done, counted (a development build's reagent and uni.flow only): reactions
  // run (subscriptions, tracks and components' renders), components rendered, events
  // handled. Unlike times, these don't depend on how busy the machine is.
  const work = {reactions: 0, renders: 0, handlers: 0};
  let patched = false;
  const patch = () => {
    const C = window.$CLJS;
    if (patched || !C?.reagent?.ratom?.Reaction || !C?.reagent?.impl?.component) return;
    patched = true;
    const R = C.reagent.ratom.Reaction.prototype, run = R._run;
    R._run = function (...a) { if (state.on) work.reactions++; return run.apply(this, a); };
    const K = C.reagent.impl.component, doRender = K.do_render, fnRender = K.functional_do_render;
    K.do_render = (c, compiler) => { if (state.on) work.renders++; return doRender(c, compiler); };
    K.functional_do_render = (compiler, c) => { if (state.on) work.renders++; return fnRender(compiler, c); };
    C.cljs.core.swap_BANG_.cljs$core$IFn$_invoke$arity$2(C.uni.flow.dispatch_listeners, ls => C.cljs.core.conj.cljs$core$IFn$_invoke$arity$2(ls, () => { if (state.on) work.handlers++; }));
  };
  window.__perf = {
    start() {
      patch();
      Object.assign(work, {reactions: 0, renders: 0, handlers: 0});
      Object.assign(state, {on: true, frames: [], long: [], lat: [], loaf: []});
      requestAnimationFrame(loop);
    },
    async stop() {
      // Let the last input's frame land.
      await new Promise(r => requestAnimationFrame(() => requestAnimationFrame(() => setTimeout(r, 50))));
      state.on = false;
      const gaps = state.frames.slice(1).map((t, i) => t - state.frames[i]);
      return {gaps, long: state.long, lat: state.lat, loaf: state.loaf, work: patched ? {...work} : null};
    }
  };
}

const pct = (xs, p) => {
  if (!xs.length) return 0;
  const s = [...xs].sort((a, b) => a - b);
  return s[Math.min(s.length - 1, Math.floor(p * s.length))];
};
const r1 = x => Math.round(x * 10) / 10;

export function summarize({gaps, long, lat, loaf, work}) {
  const per = n => (lat.length ? r1(n / lat.length) : 0);
  return {
    ...(work ? {reactionsPerEvent: per(work.reactions), rendersPerEvent: per(work.renders), handlersPerEvent: per(work.handlers)} : {}),
    frames: gaps.length,
    frameP50: r1(pct(gaps, 0.5)), frameP95: r1(pct(gaps, 0.95)), frameMax: r1(Math.max(0, ...gaps)),
    framesOver32: gaps.filter(g => g > 32).length,
    longTasks: long.length, longMax: r1(Math.max(0, ...long)),
    longFrames: loaf.length,
    latP50: r1(pct(lat, 0.5)), latP95: r1(pct(lat, 0.95)), latMax: r1(Math.max(0, ...lat)), events: lat.length
  };
}

const sleep = ms => new Promise(r => setTimeout(r, ms));

// Fires `count` events at a steady `interval`, never waiting for the page.
async function paced(count, interval, fire) {
  const start = Date.now();
  const sent = [];
  for (let i = 0; i < count; i++) {
    const due = start + i * interval;
    const wait = due - Date.now();
    if (wait > 0) await sleep(wait);
    sent.push(fire(i).catch(() => {}));
  }
  await Promise.all(sent);
}

export async function cdpFor(page) {
  return page.context().newCDPSession(page);
}

const mouse = (cdp, type, x, y, extra = {}) =>
  cdp.send('Input.dispatchMouseEvent', {type, x, y, button: 'left', buttons: type === 'mouseReleased' ? 0 : 1, clickCount: 1, ...extra});

// The main thread's CPU time in a trace: tasks' thread time (tdur, which a
// busy machine's other processes don't inflate, unlike their wall time) on
// the busiest renderer main thread.
function mainThreadCpu(trace) {
  const events = JSON.parse(trace).traceEvents ?? JSON.parse(trace);
  const mains = new Set(events.filter(e => e.ph === 'M' && e.name === 'thread_name' && e.args?.name === 'CrRendererMain')
                          .map(e => `${e.pid}:${e.tid}`));
  const byThread = new Map();
  for (const e of events) {
    if (e.ph !== 'X' || e.name !== 'RunTask' || !mains.has(`${e.pid}:${e.tid}`)) continue;
    const key = `${e.pid}:${e.tid}`;
    if (!byThread.has(key)) byThread.set(key, []);
    byThread.get(key).push({ts: e.ts, cpu: (e.tdur ?? e.dur) / 1000, wall: e.dur / 1000});
  }
  const tasks = [...byThread.values()].sort((a, b) => b.reduce((s, t) => s + t.cpu, 0) - a.reduce((s, t) => s + t.cpu, 0))[0] ?? [];
  if (!tasks.length) return {cpu: 0, cpuTaskMax: 0, span: 0};
  const start = Math.min(...tasks.map(t => t.ts)), end = Math.max(...tasks.map(t => t.ts));
  return {cpu: tasks.reduce((s, t) => s + t.cpu, 0), cpuTaskMax: Math.max(...tasks.map(t => t.cpu)), span: (end - start) / 1000};
}

// Measures `body` (async, given the page): starts the counters, runs it, stops them.
// With `trace` (the default), the main thread's CPU time is measured too:
// cpuPerSec, its milliseconds per second of interaction, and cpuTaskMax, the
// longest task's.
export async function measure(page, body, {trace = true} = {}) {
  const browser = page.context().browser();
  if (trace) await browser.startTracing(page, {categories: ['devtools.timeline', 'disabled-by-default-devtools.timeline']});
  await page.evaluate(() => window.__perf.start());
  const t0 = Date.now();
  await body();
  const elapsed = Date.now() - t0;
  const result = summarize(await page.evaluate(() => window.__perf.stop()));
  if (trace) {
    const {cpu, cpuTaskMax} = mainThreadCpu((await browser.stopTracing()).toString());
    Object.assign(result, {cpuPerSec: Math.round(cpu / (elapsed / 1000)), cpuTaskMax: r1(cpuTaskMax),
                           cpuPerEvent: result.events ? r1(cpu / result.events) : 0});
  }
  return result;
}

// A press at `from`, `steps` moves to `to` at `interval` ms, a release.
// Only the moves are measured.
// `around` (async fn of the moving) wraps the moves, e.g. with a profiler.
export async function dragPath(page, cdp, from, to, {steps = 90, interval = 16, modifiers = 0, trace = true, around = f => f(), wait = 300} = {}) {
  await page.mouse.move(from.x, from.y);
  await mouse(cdp, 'mousePressed', from.x, from.y, {modifiers});
  // A first nudge past the drag threshold, then measure the steady drag.
  await mouse(cdp, 'mouseMoved', from.x + 6, from.y + 6, {modifiers});
  await sleep(wait);
  const result = await around(() => measure(page, () => paced(steps, interval, i => {
    const f = (i + 1) / steps;
    return mouse(cdp, 'mouseMoved', from.x + 6 + (to.x - from.x - 6) * f, from.y + 6 + (to.y - from.y - 6) * f, {modifiers});
  }), {trace}));
  await mouse(cdp, 'mouseReleased', to.x, to.y, {modifiers});
  return result;
}

// `steps` wheel events at (x, y), each by (dx, dy), `modifiers` 2 for ctrl (zoom).
export async function wheel(page, cdp, {x, y}, {dx = 0, dy = 0, steps = 90, interval = 16, modifiers = 0, trace = true} = {}) {
  await page.mouse.move(x, y);
  return measure(page, () => paced(steps, interval, () =>
    cdp.send('Input.dispatchMouseEvent', {type: 'mouseWheel', x, y, deltaX: dx, deltaY: dy, modifiers})), {trace});
}

// Types `text` a character every `interval` ms, as keydown/char/keyup.
export async function typeText(page, cdp, text, {interval = 60, trace = true} = {}) {
  return measure(page, () => paced(text.length, interval, async i => {
    const ch = text[i];
    await cdp.send('Input.dispatchKeyEvent', {type: 'keyDown', text: ch, unmodifiedText: ch, key: ch});
    await cdp.send('Input.dispatchKeyEvent', {type: 'keyUp', key: ch});
  }), {trace});
}

export {sleep};
