#!/usr/bin/env node
// Interaction smoothness report (see measure.mjs for what is measured):
// dragging 1, 20 and 200 notes, panning, zooming, resizing, typing into a
// sticky and into a doc, on a board of 200 notes.
//
//   node parity/perf/interactions.mjs                    local mode, ours and the reference
//   node parity/perf/interactions.mjs --target next      ours only
//   node parity/perf/interactions.mjs --server http://localhost:8901
//                                                        server mode, ours, with a second
//                                                        person watching the board
//   --runs 3 (each case's median run is shown), --cases drag1,drag20,...
//   --json <file> writes every run.
import {writeFile} from 'node:fs/promises';
import path from 'node:path';
import {startTargets, launchBrowser, settle, VIEWPORT, ROOT} from '../lib/harness.mjs';
import {serve} from '../lib/serve.mjs';
import {stickyFixture} from './fixture.mjs';
import {instrument, cdpFor, dragPath, wheel, typeText, sleep, measure} from './measure.mjs';

const args = process.argv.slice(2);
const option = (name, dflt) => { const i = args.indexOf('--' + name); return i >= 0 ? args[i + 1] : dflt; };
const server = option('server', null);
// Targets: reference, next (the development build, target/next) and release
// (an optimized build in target/release-perf: npx shadow-cljs release app
// --config-merge '{:output-dir "target/release-perf/js" :closure-defines {parity.probe/enabled true}}').
const targets = server ? ['next'] : (option('target', 'both') === 'both' ? ['reference', 'next'] : option('target').split(','));
const runs = Number(option('runs', 3));
const ALL = ['idle', 'drag1', 'drag20', 'drag200', 'pan', 'zoom', 'resize', 'type-sticky', 'type-doc'];
const cases = option('cases', ALL.join(',')).split(',');
const N = 200, SCALE = 0.5, X0 = 200, Y0 = 200, TOP = 48;

// Where a note of the fixture is on the page (the canvas starts below the 48px title bar).
const win = ({x, y, width, height}) => ({x: x * SCALE, y: y * SCALE + TOP, width: width * SCALE, height: height * SCALE});
const center = r => ({x: r.x + r.width / 2, y: r.y + r.height / 2});

async function openLocal(browser, url, fixture) {
  const ctx = await browser.newContext({viewport: VIEWPORT, deviceScaleFactor: 1});
  await ctx.addInitScript(f => {
    if (f && !sessionStorage.getItem('perf-fixture')) {
      localStorage.setItem('boards.document.v1', f);
      sessionStorage.setItem('perf-fixture', '1');
    }
  }, fixture);
  await ctx.addInitScript(instrument);
  const page = await ctx.newPage();
  page.on('pageerror', e => console.log('pageerror', e.message));
  await page.goto(url + '/?parity=1');
  await page.waitForFunction(() => window.__parity?.ready?.(), null, {timeout: 60000});
  await settle(page);
  await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
  await settle(page);
  // The board's first drawing done.
  await sleep(3000);
  return {ctx, page};
}

// Server mode: Alice's board with the same 200 notes (added through the MCP
// API), Bob watching it. Returns Alice's page.
async function openServer(browser, watcherBrowser) {
  const run = Date.now().toString(36);
  const login = async (name, path) => {
    const ctx = await (name === 'Bob' ? watcherBrowser : browser).newContext({viewport: VIEWPORT, deviceScaleFactor: 1});
    await ctx.addInitScript(instrument);
    const page = await ctx.newPage();
    page.on('pageerror', e => console.log(`[${name}] pageerror`, e.message));
    const email = `${name.toLowerCase()}-perf-${run}@test.dev`;
    await page.goto(`${server}/auth/dev-login?email=${encodeURIComponent(email)}&name=${name}&next=${encodeURIComponent(path)}`);
    await page.waitForFunction(() => window.__boards?.connected(), null, {timeout: 30000});
    return {ctx, page};
  };
  const api = (page, action, params) => page.evaluate(async ([action, params]) => {
    const res = await fetch(`/api/${action}`, {method: 'POST', headers: {'content-type': 'application/json'}, body: JSON.stringify({params})});
    return res.json();
  }, [action, params]);
  const alice = await login('Alice', '/');
  const workspaceId = await alice.page.evaluate(() => window.__boards.workspaceId());
  const boardId = await alice.page.evaluate(() => window.__boards.selectedId());
  const {token} = await api(alice.page, 'account.create-api-token', {name: 'perf'});
  const {layout} = stickyFixture(N, {x0: X0, y0: Y0});
  const objects = layout.map((r, i) => ({type: 'sticky', x: r.x, y: r.y, width: r.width, height: r.height, text: `Note ${i}`}));
  for (let i = 0; i < objects.length; i += 50) {
    const res = await fetch(`${server}/mcp`, {method: 'POST', headers: {'content-type': 'application/json', authorization: `Bearer ${token}`},
      body: JSON.stringify({jsonrpc: '2.0', id: 1, method: 'tools/call', params: {name: 'add_objects', arguments: {board_id: boardId, objects: objects.slice(i, i + 50)}}})});
    const body = await res.json();
    if (body.result?.isError || body.error) throw new Error(JSON.stringify(body).slice(0, 300));
  }
  await alice.page.waitForFunction(n => window.__boards.objects().filter(o => !o.deleted).length >= n, N, {timeout: 60000});
  const {['invite-url']: inviteUrl} = await api(alice.page, 'workspace.invite', {'workspace-id': workspaceId, email: `bob-perf-${run}@test.dev`});
  const bob = await login('Bob', new URL(inviteUrl).pathname);
  await bob.page.waitForFunction(n => window.__boards.objects().filter(o => !o.deleted).length >= n, N, {timeout: 60000});
  for (const p of [alice.page, bob.page]) await p.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
  // Alice's view as in local mode: 50%, the board's origin at the canvas's corner.
  await alice.page.evaluate(([scale]) => {
    const c = $CLJS.cljs.core, flow = $CLJS.uni.flow;
    const vk = flow.sub(c.deref(flow.app_db), c.keyword('board.viewport.main.state', 'selected-file-viewport-key'));
    flow.dispatch_sync(c.keyword('board.viewport.state', 'set-zoom'), vk, 1 / scale);
    flow.dispatch_sync(c.keyword('board.viewport.state', 'set-offset'), vk, c.PersistentArrayMap.fromArray([c.keyword('x'), 0, c.keyword('y'), 0], true));
  }, [SCALE]);
  await settle(alice.page);
  return {page: alice.page, ctxs: [alice.ctx, bob.ctx], watcher: bob.page};
}

async function runCase(page, cdp, name, target) {
  const {layout} = stickyFixture(N, {x0: X0, y0: Y0});
  const note = i => win(layout[i]);
  const escape = async () => { await page.keyboard.press('Escape'); await page.keyboard.press('Escape'); await settle(page); };
  await escape();
  await page.mouse.click(1300, 900);
  await settle(page);
  switch (name) {
    case 'idle':
      return measure(page, () => sleep(1500));
    case 'drag1':
      return dragPath(page, cdp, center(note(0)), {x: center(note(0)).x + 400, y: center(note(0)).y + 300});
    case 'drag20': {
      // A box around the first two rows of ten.
      const last = note(19);
      await page.mouse.move(note(0).x - 20, note(0).y - 20);
      await page.mouse.down();
      await page.mouse.move(last.x + last.width + 5, last.y + last.height + 5, {steps: 8});
      await page.mouse.up();
      await settle(page);
      return dragPath(page, cdp, center(note(0)), {x: center(note(0)).x + 400, y: center(note(0)).y + 300});
    }
    case 'drag200':
      await page.keyboard.press('ControlOrMeta+a');
      await settle(page);
      return dragPath(page, cdp, center(note(0)), {x: center(note(0)).x + 400, y: center(note(0)).y + 300});
    case 'pan':
      return wheel(page, cdp, {x: 700, y: 500}, {dy: 8, dx: 3});
    case 'zoom':
      return wheel(page, cdp, {x: 700, y: 500}, {dy: -3, modifiers: 2});
    case 'resize': {
      const r = note(0);
      await page.mouse.click(r.x + 20, r.y + 20);
      await settle(page);
      await sleep(600);
      const corner = {x: r.x + r.width, y: r.y + r.height};
      return dragPath(page, cdp, corner, {x: corner.x + 200, y: corner.y + 150});
    }
    case 'type-sticky': {
      const r = note(0);
      await page.mouse.dblclick(r.x + 30, r.y + 60);
      await settle(page);
      await sleep(400);
      await page.keyboard.press('ControlOrMeta+End');
      return typeText(page, cdp, ' the quick brown fox jumps over the lazy dog');
    }
    case 'type-doc': {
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
      return typeText(page, cdp, 'the quick brown fox jumps over the lazy dog, again and again');
    }
  }
  throw new Error('unknown case ' + name);
}

const median = rs => [...rs].sort((a, b) => a.frameP95 - b.frameP95 || a.latP95 - b.latP95)[Math.floor(rs.length / 2)];

const browser = await launchBrowser();
// The watcher in a browser of its own, so the traces show Alice's page alone.
const watcherBrowser = server ? await launchBrowser() : null;
const servers = server ? {} : await startTargets(targets.filter(t => t !== 'release' && t !== 'base'));
// base: another checkout's development build, PERF_BASE=<its project dir> (for before/after).
if (targets.includes('base')) servers.base = await serve({roots: [path.join(process.env.PERF_BASE, 'target/next'), ...['src/html', 'public'].map(r => path.join(ROOT, r))]});
if (targets.includes('release')) servers.release = await serve({roots: ['target/release-perf', 'src/html', 'public'].map(r => path.join(ROOT, r))});
const all = [];
const fixture = stickyFixture(N, {x0: X0, y0: Y0}).fixture;
for (const target of targets) {
  for (const name of cases) {
    const results = [];
    for (let i = 0; i < runs; i++) {
      // A fresh page per run: each case starts from the same board.
      const opened = server ? await openServer(browser, watcherBrowser) : await openLocal(browser, servers[target].url, fixture);
      const {page} = opened;
      const cdp = await cdpFor(page);
      const watcherOn = opened.watcher && (await opened.watcher.evaluate(() => window.__perf.start()), true);
      try {
        const r = await runCase(page, cdp, name, target);
        if (watcherOn) {
          const w = await opened.watcher.evaluate(() => window.__perf.stop());
          const {summarize} = await import('./measure.mjs');
          const s = summarize(w);
          Object.assign(r, {watchFrameP95: s.frameP95, watchFrameMax: s.frameMax, watchLong: s.longTasks, watchLongMax: s.longMax,
                            ...(w.work ? {watchReactionsPerEvent: Math.round(w.work.reactions / Math.max(1, r.events)),
                                          watchRendersPerEvent: Math.round(w.work.renders / Math.max(1, r.events))} : {})});
        }
        results.push(r);
        all.push({target, mode: server ? 'server' : 'local', name, ...r});
      } catch (e) {
        console.log(`${target} ${name}: ${e.message.split('\n')[0]}`);
      }
      for (const c of opened.ctxs || [opened.ctx]) await c.close();
    }
    if (!results.length) continue;
    const m = median(results);
    console.log(`${target.padEnd(9)} ${server ? 'server' : 'local '} ${name.padEnd(11)} frames p50 ${m.frameP50} p95 ${m.frameP95} max ${m.frameMax} >32ms ${m.framesOver32}/${m.frames}` +
                ` | main thread cpu ${m.cpuPerSec} ms/s, ${m.cpuPerEvent} ms/event, task max ${m.cpuTaskMax}` +
                (m.reactionsPerEvent !== undefined ? ` | per event: ${m.reactionsPerEvent} reactions, ${m.rendersPerEvent} renders` : '') +
                ` | long tasks ${m.longTasks} max ${m.longMax} | input->paint p50 ${m.latP50} p95 ${m.latP95} max ${m.latMax} (${m.events})` +
                (m.watchFrameP95 !== undefined ? ` | watcher frames p95 ${m.watchFrameP95} max ${m.watchFrameMax} long ${m.watchLong} max ${m.watchLongMax}` +
                 (m.watchReactionsPerEvent !== undefined ? `, ${m.watchReactionsPerEvent} reactions, ${m.watchRendersPerEvent} renders per event of the editor` : '') : ''));
  }
}
await browser.close();
await watcherBrowser?.close();
for (const s of Object.values(servers)) s.close?.();
const json = option('json', null);
if (json) await writeFile(json, JSON.stringify(all, null, 1));
