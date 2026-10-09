#!/usr/bin/env node
// Lists the mounted components and subscriptions that read the whole app db
// (deref uni.flow/app-db while rendering, or a subscription of the db
// itself): they run again after every change of the db, a pointer move's
// too. Development build only (reads reagent's internals).
//
//   node parity/perf/db-watchers.mjs [--select | --edit]   (with notes selected; typing into a note)
import {startTargets, launchBrowser, settle, VIEWPORT} from '../lib/harness.mjs';
import {stickyFixture} from './fixture.mjs';

const args = process.argv.slice(2);
const servers = await startTargets(['next']);
const browser = await launchBrowser();
const {fixture} = stickyFixture(30, {x0: 200, y0: 200});
const ctx = await browser.newContext({viewport: VIEWPORT, deviceScaleFactor: 1});
await ctx.addInitScript(f => {
  if (!sessionStorage.getItem('perf-fixture')) { localStorage.setItem('boards.document.v1', f); sessionStorage.setItem('perf-fixture', '1'); }
}, fixture);
const page = await ctx.newPage();
await page.goto(servers.next.url + '/?parity=1');
await page.waitForFunction(() => window.__parity?.ready?.(), null, {timeout: 60000});
await settle(page);
await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
await settle(page);
if (args.includes('--select')) {
  await page.mouse.move(80, 130); await page.mouse.down(); await page.mouse.move(1400, 330, {steps: 8}); await page.mouse.up();
  await settle(page);
  await page.waitForTimeout(800);
}
if (args.includes('--edit')) {
  await page.mouse.dblclick(130, 200);
  await settle(page);
  await page.waitForTimeout(500);
  await page.keyboard.type('ab');
  await settle(page);
  await page.waitForTimeout(500);
}
const found = await page.evaluate(() => {
  const c = $CLJS.cljs.core, db = $CLJS.uni.flow.app_db, C = $CLJS.reagent.impl.component;
  const out = {components: {}, subs: {}};
  // Components: their render reaction's dependencies.
  const root = document.getElementById('root');
  const key = Object.keys(root).find(k => k.startsWith('__reactContainer'));
  const walk = f => {
    for (; f; f = f.sibling) {
      const inst = f.stateNode;
      const rx = inst && inst.cljsRatom;
      if (rx && (rx.watching || []).includes(db)) {
        const n = C.component_name(inst) || '?';
        out.components[n] = (out.components[n] || 0) + 1;
      }
      walk(f.child);
    }
  };
  walk(root[key]);
  // Function components (:f>) keep theirs in a hook; their reaction is reachable through the
  // component's `reagentState`. Subscriptions: the cached reactions reading the db itself.
  c.run_BANG_(e => {
    const r = c.val(e);
    if ((r.watching || []).includes(db)) {
      const id = c.str(c.get(c.first(c.key(e)), c.keyword('re-frame', 'q')));
      out.subs[id] = (out.subs[id] || 0) + 1;
    }
  }, c.deref($CLJS.re_frame.subs.query__GT_reaction));
  return out;
});
console.log('components reading the db:');
for (const [n, k] of Object.entries(found.components).sort((a, b) => b[1] - a[1])) console.log(String(k).padStart(5), n);
console.log('subscriptions of the db:', Object.keys(found.subs).length);
for (const [n, k] of Object.entries(found.subs).sort((a, b) => b[1] - a[1])) console.log(String(k).padStart(5), n);
await browser.close();
for (const s of Object.values(servers)) s.close?.();
