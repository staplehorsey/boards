#!/usr/bin/env node
// A seeded UI fuzzer: plays random but reproducible sequences of real interactions (tools, clicks and
// drags on the canvas, typing and shortcuts, menus and context bars, panels, switching boards, docs
// and tabs, resizing, the theme, reloads, and in server mode a second client editing at the same
// time) and checks invariants after every step: no page or console errors, no stuck tool, editor,
// drag or menu, focus somewhere sensible, the selection only naming live objects, no NaN or
// zero-size geometry, no panel stranded off screen, a reload keeping the board, docs whose DOM and
// store agree and whose caret stays in the editor, and in server mode both clients converging.
// A failure prints its seed and the shortest sequence that still shows it (shrunk automatically),
// and writes it to parity/out-fuzz/<name>.json for --replay.
//
//   node parity/fuzz.mjs                                  # the gate: a few short seeds, local
//   node parity/fuzz.mjs --seeds 50 --steps 200 [--mode board|doc|mixed] [--seed 7]
//   node parity/fuzz.mjs --server http://localhost:8906   # server mode, two clients
//   node parity/fuzz.mjs --replay parity/out-fuzz/<name>.json [--compare | --target reference] [--trace]
//
// --compare (with --replay) plays the steps on the original and on ours side by side and prints where
// what a person sees differs; --target reference replays on the original alone (DOM invariants only).
// --no-shrink skips shrinking; --shrink-time <s> bounds it; --dump prints the doc editor's DOM and
// saves a screenshot at a failure.
import {mkdir, readFile, writeFile} from 'node:fs/promises';
import path from 'node:path';
import {ROOT, launchBrowser, startTargets} from './lib/harness.mjs';

const args = process.argv.slice(2);
const opt = (name, def) => { const i = args.indexOf('--' + name); return i >= 0 ? args[i + 1] : def; };
const flag = name => args.includes('--' + name);
const SEEDS = +opt('seeds', 3);
const FIRST = +opt('seed', 1);
const STEPS = +opt('steps', 40);
const MODE = opt('mode', 'mixed');
const SERVER = opt('server', null);
const TARGET = opt('target', 'next');
const SHRINK = !flag('no-shrink');
const SHRINK_TIME = +opt('shrink-time', 300) * 1000;
const TRACE = flag('trace');
const OUT = path.join(ROOT, 'parity/out-fuzz');
const VIEWPORT = {width: 1280, height: 860};
const log = (...a) => console.log(...a);

// ---------------------------------------------------------------------------
// Randomness

function rng(seed) {
  let a = seed >>> 0;
  const next = () => { a = (a + 0x6d2b79f5) >>> 0; let t = a; t = Math.imul(t ^ (t >>> 15), t | 1); t ^= t + Math.imul(t ^ (t >>> 7), t | 61); return ((t ^ (t >>> 14)) >>> 0) / 4294967296; };
  const r = {next, int: (lo, hi) => lo + Math.floor(next() * (hi - lo + 1)), pick: xs => xs[Math.floor(next() * xs.length)], chance: p => next() < p,
    weighted: table => { const total = table.reduce((s, [w]) => s + w, 0); let x = next() * total; for (const [w, v] of table) { if ((x -= w) < 0) return v; } return table[table.length - 1][1]; }};
  return r;
}

// Before any page script: the page's own randomness seeded per load (so ids made after a reload
// differ from those before it), and dialogs that would block or leave the page stubbed out.
function initScript({seed, salted, fixture}) {
  // Where each console error came from (its stack), for the report: the message alone seldom says.
  const error = console.error;
  console.error = (...args) => { window.__fuzzErrorStacks = [...(window.__fuzzErrorStacks || []).slice(-9), String(new Error().stack)]; return error.apply(console, args); };
  const loads = +(sessionStorage.getItem('fuzz-loads') || 0) + 1;
  sessionStorage.setItem('fuzz-loads', String(loads));
  let s = (seed * 7919 + loads * 104729 + (salted ? Math.floor(performance.timeOrigin * 1000) : 0)) >>> 0 || 1;
  Math.random = () => { s ^= s << 13; s ^= s >>> 17; s ^= s << 5; return (s >>> 0) / 4294967296; };
  const hex = () => Math.floor(Math.random() * 16).toString(16);
  crypto.randomUUID = () => 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, c => (c === 'x' ? hex() : (8 + Math.floor(Math.random() * 4)).toString(16)));
  sessionStorage.setItem('boards.fuzz', '1');
  window.print = () => {};
  window.open = () => null;
  if (fixture && !sessionStorage.getItem('fuzz-fixture')) {
    localStorage.setItem('boards.document.v1', fixture);
    sessionStorage.setItem('fuzz-fixture', '1');
  }
}

// ---------------------------------------------------------------------------
// In-page observation

// Interactive things on screen a person could click, as {label, nth, role}: the label is the
// accessible name (or the text), nth tells same-named ones apart.
function controlsInPage() {
  const SKIP = /sign ?out|log ?out|delete account|leave workspace|download|export|print|help|feedback|what's new|contact|privacy|terms|documentation|keyboard shortcuts|import|upload|replace file|open in new|github|discord|twitter|install|desktop app/i;
  const seen = new Map();
  const out = [];
  const els = document.querySelectorAll('button, [role=button], [role=menuitem], [role=menuitemcheckbox], [role=menuitemradio], [role=option], [role=tab], [role=switch], [role=checkbox], [aria-description], a[href]');
  for (const el of els) {
    const r = el.getBoundingClientRect();
    if (r.width < 4 || r.height < 4 || r.right < 0 || r.bottom < 0 || r.left > innerWidth || r.top > innerHeight) continue;
    if (el.disabled || el.getAttribute('aria-disabled') === 'true') continue;
    if (el.tagName === 'A' && (el.target === '_blank' || /^(https?:|mailto:)/.test(el.getAttribute('href') || '') && !el.href.startsWith(location.origin))) continue;
    if (el.closest('[data-fuzz-skip]')) continue;
    const x = r.left + r.width / 2, y = r.top + r.height / 2;
    const top = document.elementFromPoint(x, y);
    if (!top || !(el === top || el.contains(top) || top.contains(el))) continue;
    const label = (el.getAttribute('aria-label') || el.getAttribute('aria-description') || el.innerText || el.getAttribute('title') || '').replace(/\s+/g, ' ').trim().slice(0, 50);
    if (!label || SKIP.test(label)) continue;
    const nth = seen.get(label) || 0;
    seen.set(label, nth + 1);
    out.push({label, nth, role: el.getAttribute('role') || el.tagName.toLowerCase()});
  }
  return out;
}

// Finds the control {label, nth} again and answers its centre, or null.
function findControlInPage({label, nth}) {
  let n = 0;
  const els = document.querySelectorAll('button, [role=button], [role=menuitem], [role=menuitemcheckbox], [role=menuitemradio], [role=option], [role=tab], [role=switch], [role=checkbox], [aria-description], a[href]');
  for (const el of els) {
    const r = el.getBoundingClientRect();
    if (r.width < 4 || r.height < 4 || r.right < 0 || r.bottom < 0 || r.left > innerWidth || r.top > innerHeight) continue;
    const l = (el.getAttribute('aria-label') || el.getAttribute('aria-description') || el.innerText || el.getAttribute('title') || '').replace(/\s+/g, ' ').trim().slice(0, 50);
    if (l !== label) continue;
    if (n++ === nth) return {x: r.left + r.width / 2, y: r.top + r.height / 2};
  }
  return null;
}

// Everything the invariants look at, read in one go.
function observeInPage() {
  const visible = el => { if (!el || !el.isConnected) return false; const r = el.getBoundingClientRect(); if (r.width === 0 && r.height === 0) return false; const cs = getComputedStyle(el); return cs.visibility !== 'hidden' && cs.display !== 'none'; };
  const describe = el => el ? (el.tagName.toLowerCase() + (el.id ? '#' + el.id.slice(0, 40) : '') + (el.getAttribute('data-wc') ? `[data-wc=${el.getAttribute('data-wc')}]` : '') + (el.getAttribute('aria-label') ? `[aria-label="${el.getAttribute('aria-label')}"]` : '')) : 'null';
  const fz = window.__parity?.fuzz?.() ?? null;
  const active = document.activeElement;
  let focusProblem = null;
  if (active && active !== document.body && active !== document.documentElement) {
    if (!active.isConnected) focusProblem = 'focus on a detached element ' + describe(active);
    else if (!visible(active) && !active.closest('[data-wc=editor-hidden-input], [aria-hidden=true]') && active.tagName !== 'IFRAME') {
      // A hidden input that takes keys for the canvas is fine as long as it is inside the app.
      const cs = getComputedStyle(active);
      if (!(active.tagName === 'TEXTAREA' || active.tagName === 'INPUT') || cs.display === 'none') focusProblem = 'focus on an invisible element ' + describe(active);
    }
  }
  // Floating things (menus, dialogs, popovers, panels) must be on screen.
  const stranded = [];
  for (const el of document.querySelectorAll('[role=menu], [role=dialog], [role=listbox], [role=tooltip], [data-wc$=panel], [data-wc$=sidebar], [data-wc$=menu], [data-wc$=popover]')) {
    if (!visible(el)) continue;
    const r = el.getBoundingClientRect();
    const w = Math.min(r.right, innerWidth) - Math.max(r.left, 0), h = Math.min(r.bottom, innerHeight) - Math.max(r.top, 0);
    if (w < Math.min(8, r.width) || h < Math.min(8, r.height)) stranded.push(describe(el) + ` at ${Math.round(r.left)},${Math.round(r.top)} ${Math.round(r.width)}x${Math.round(r.height)}`);
  }
  // (A select's field is a listbox too, with its options elsewhere once open: a list counts when it
  // holds its options.)
  const menus = [...document.querySelectorAll('[role=menu], [role=listbox]')].filter(visible)
    .filter(el => el.getAttribute('role') === 'menu' || el.querySelector('[role=option]')).map(describe);
  // The doc on screen.
  let doc = null;
  const editor = document.querySelector('[data-wc=page-viewport] [contenteditable=true]');
  if (editor && fz?.blocks) {
    const ids = [...editor.querySelectorAll('[data-block-id]')].map(el => el.getAttribute('data-block-id'));
    // (The title is the doc's own text, not a block item: it has no node key.)
    const title = editor.querySelector('[data-block-id]');
    // A block's leaves carry its node key (data-nidx): one key per block. (A table's cells are
    // editors of their own, each with its own keys: one may well have a paragraph's.)
    const nidx = [...editor.querySelectorAll('[data-block-id]')].filter(el => el !== title).map(el => {
      const keys = new Set([...el.querySelectorAll('[data-nidx]')].filter(x => x.closest('[data-block-id]') === el && x.closest('[data-slate-editor]') === editor).map(x => x.getAttribute('data-nidx')));
      return keys.size ? [...keys].join(' ') : null;
    }).filter(k => k !== null);
    const text = el => { const c = el.cloneNode(true); c.querySelectorAll('[data-block-id], [contenteditable=false]').forEach(x => x.remove()); return c.textContent.replace(/[​⁠﻿]/g, ''); };
    // (A table's head and rows are items of their own, not blocks.)
    const blocks = [...editor.querySelectorAll('[data-block-id]')].map(el => ({id: el.getAttribute('data-block-id'), text: text(el),
      table: !!el.closest('[data-wc=table-block], table')}));
    const sel = getSelection();
    const inEditor = !!(sel.focusNode && editor.contains(sel.focusNode));
    let caret = null;
    if (inEditor && sel.rangeCount) {
      const range = sel.getRangeAt(0).cloneRange();
      range.collapse(false);
      let r = range.getClientRects()[0] || range.getBoundingClientRect();
      if ((!r || (r.width === 0 && r.height === 0 && r.x === 0)) && sel.focusNode) {
        const el = sel.focusNode.nodeType === 1 ? sel.focusNode : sel.focusNode.parentElement;
        r = el.getBoundingClientRect();
      }
      const vp = document.querySelector('[data-wc=page-viewport]').getBoundingClientRect();
      caret = {x: r.x, y: r.y, h: r.height, onScreen: r.height > 0 && r.bottom > Math.max(0, vp.top) - 2 && r.top < Math.min(innerHeight, vp.bottom) + 2};
    }
    doc = {ids, nidx, blocks, focused: editor.contains(active), inEditor, caret};
  }
  return {fz, active: describe(active), focusProblem, stranded, menus, doc,
    dialogs: [...document.querySelectorAll('[role=dialog]')].filter(visible).map(describe),
    url: location.pathname + location.search};
}

// ---------------------------------------------------------------------------
// Actions: plain data, so a run can be replayed and shrunk.

const TOOLS = ['Select', 'Pan', 'Diagram shapes', 'Sticky note', 'Mind map', 'Connector', 'Text', 'Icon', 'Link', 'Freehand drawing', 'Section', 'Template', 'All tools', 'Diagram mode', 'Wireframe mode', 'Card mode'];
const BOARD_KEYS = ['Escape', 'Escape', 'Enter', 'Tab', 'Shift+Tab', 'Delete', 'Backspace', 'Control+z', 'Control+Shift+z', 'Control+y', 'Control+a', 'Control+d', 'Control+c', 'Control+v', 'Control+x', 'Control+g', 'Control+Shift+g',
  'ArrowLeft', 'ArrowRight', 'ArrowUp', 'ArrowDown', 'Shift+ArrowRight', 'Alt+ArrowDown', 'Alt+ArrowRight', 'r', 'o', 's', 'n', 't', 'c', 'l', 'p', 'm', 'v', 'h', 'e', 'Control+k', 'Control+/', 'Control+=', 'Control+-', 'Control+0', 'Shift+1', 'Shift+2', 'Control+b', 'Control+i', 'Control+Shift+h', 'Control+]', 'Control+[', 'Control+l', 'F2', 'Space'];
const DOC_KEYS = ['Enter', 'Enter', 'Backspace', 'Backspace', 'Delete', 'Tab', 'Shift+Tab', 'Escape', 'ArrowLeft', 'ArrowRight', 'ArrowUp', 'ArrowDown', 'Shift+ArrowUp', 'Shift+ArrowDown', 'Shift+ArrowLeft', 'Shift+ArrowRight', 'Home', 'End', 'Shift+Home', 'Shift+End', 'Control+a',
  'Control+z', 'Control+Shift+z', 'Control+y', 'Control+b', 'Control+i', 'Control+u', 'Control+k', 'Control+c', 'Control+x', 'Control+v', 'Control+Shift+v', 'Shift+Enter', 'Control+Enter', 'Alt+Shift+ArrowUp', 'Alt+Shift+ArrowDown', 'Control+Alt+1', 'Control+Alt+2', 'Control+Alt+0', 'Control+Shift+7', 'Control+Shift+8', 'Control+Shift+9', 'Control+d'];
const WORDS = ['hello', 'world', 'Lorem ipsum', 'x', 'é ünï', '😀', 'a b c', '1. ', '- ', '[] ', '# ', '## ', '> ', '``` ', '---', ':smile', '@', '[[', 'https://example.com ', '**bold** ', '_em_ '];
const SLASH = ['heading', 'bullet', 'numbered', 'check', 'toggle', 'quote', 'callout', 'code', 'divider', 'table', 'board', 'doc', 'image', 'mention', 'emoji', 'date', 'h2', 'text'];
const PASTES = [
  {text: 'pasted line'},
  {text: 'one\ntwo\nthree'},
  {html: '<p>para <b>bold</b></p><ul><li>li 1</li><li>li 2</li></ul>', text: 'para bold\nli 1\nli 2'},
  {html: '<h1>Head</h1><p>after</p>', text: 'Head\nafter'},
  {text: '- md item\n- md item 2\n\n# md heading'},
  {html: '<table><tr><td>a</td><td>b</td></tr><tr><td>c</td><td>d</td></tr></table>', text: 'a\tb\nc\td'},
  {text: 'https://example.com/page'}
];

const canvasPoint = (r, nearObjects) => {
  if (nearObjects?.length && r.chance(0.6)) {
    const o = r.pick(nearObjects).window;
    if (o) return [Math.round(o.x + r.next() * o.width), Math.round(o.y + r.next() * o.height)];
  }
  return [r.int(420, VIEWPORT.width - 60), r.int(110, VIEWPORT.height - 110)];
};

async function generate(r, page, mode, state) {
  const objects = await page.evaluate(() => window.__parity?.objects?.() ?? []).catch(() => []);
  const near = objects.filter(o => o.window && o.window.width > 0);
  const inDoc = state.obs?.doc != null;
  const common = [
    [3, () => ({do: 'control', ...r.pick(state.controls?.length ? state.controls : [{label: 'Select', nth: 0}])})],
    [1, () => ({do: 'panel', which: r.pick(['sidebar', 'comments', 'history', 'templates', 'ai', 'settings', 'inbox', 'search', 'command', 'backlinks', 'present'])})],
    [1, () => ({do: 'switch', which: r.pick(['item', 'item', 'new-board', 'new-doc', 'new-tabbed', 'tab', 'new-tab']), k: r.next(), k2: r.next()})],
    [0.5, () => ({do: 'resize', width: r.pick([1280, 1024, 800, 600, 1440, 390]), height: r.pick([860, 700, 600, 900, 844])})],
    [0.5, () => ({do: 'theme', scheme: r.pick(['dark', 'light'])})],
    [0.5, () => ({do: 'reload'})],
    [1, () => ({do: 'reset'})],
    [0.5, () => ({do: 'wheel', x: r.int(420, 1200), y: r.int(120, 760), dx: r.int(-300, 300), dy: r.int(-300, 300), ctrl: r.chance(0.4)})]
  ];
  if (SERVER) common.push([2, () => ({do: 'remote', what: r.pick(['sticky', 'move', 'delete', 'type', 'type', 'undo']), k: r.next(), k2: r.next(), k3: r.next()})]);
  const board = [
    [4, () => ({do: 'tool', name: r.pick(TOOLS)})],
    [5, () => ({do: 'click', at: canvasPoint(r, near), button: r.chance(0.15) ? 'right' : 'left', count: r.chance(0.15) ? 2 : 1, shift: r.chance(0.1)})],
    [4, () => ({do: 'drag', from: canvasPoint(r, near), to: canvasPoint(r), alt: r.chance(0.08), shift: r.chance(0.08)})],
    [4, () => ({do: 'key', key: r.pick(BOARD_KEYS)})],
    [3, () => ({do: 'type', text: r.pick(WORDS)})]
  ];
  const doc = [
    [8, () => ({do: 'type', text: r.pick(WORDS)})],
    [10, () => ({do: 'key', key: r.pick(DOC_KEYS)})],
    [3, () => ({do: 'clickBlock', nth: r.int(0, 12), fx: r.next(), fy: r.next(), shift: r.chance(0.15), count: r.chance(0.1) ? 2 : 1})],
    [2, () => ({do: 'dragBlocks', from: r.int(0, 8), to: r.int(0, 8), fa: r.next(), fb: r.next()})],
    [2, () => ({do: 'slash', command: r.pick(SLASH), enter: r.chance(0.8)})],
    [2, () => ({do: 'paste', ...r.pick(PASTES)})],
    [1, () => ({do: 'rightClickBlock', nth: r.int(0, 8)})]
  ];
  const table = mode === 'doc' || (mode === 'mixed' && inDoc) ? [...common, ...doc] : [...common, ...board];
  return r.weighted(table.map(([w, f]) => [w, f]))();
}

const describeAction = a => {
  const {do: d, ...rest} = a;
  return d + ' ' + JSON.stringify(rest);
};

// ---------------------------------------------------------------------------
// Sessions: the page (and in server mode a second client) a run plays on.

let servers = null;
let fixture = null;
async function openSession(browser, seed, {target = TARGET, user} = {}) {
  const session = {errors: [], target};
  const newPage = async (name) => {
    const ctx = await browser.newContext({viewport: VIEWPORT, deviceScaleFactor: 1, reducedMotion: 'reduce', permissions: ['clipboard-read', 'clipboard-write']});
    // Ids made from the same random stream would be the same ids: in server mode every page takes a
    // fresh stream (the server keeps the ids of every run, and the two clients share it); locally
    // the stream is the seed's, so a run replays.
    await ctx.addInitScript(initScript, {seed, salted: !!SERVER, fixture: SERVER ? null : fixture});
    const page = await ctx.newPage();
    page.setDefaultTimeout(4000);
    page.on('pageerror', e => session.errors.push({kind: 'pageerror', client: name, message: String(e.message).split('\n')[0], details: String(e.stack || '').split('\n').slice(1, 6).join(' | ')}));
    page.on('console', m => {
      if (m.type() !== 'error') return;
      const text = m.text();
      // The browser's own report of a failed request is not the app's error (the app reports those it cares about).
      if (/^Failed to load resource/.test(text)) return;
      const entry = {kind: 'console', client: name, message: text.split('\n')[0].slice(0, 300)};
      session.errors.push(entry);
      // React's warnings are format strings: the details (which property, which component) are in
      // the arguments; they fill in the message as it is read.
      // (Its stack, past React's own frames, says which code did it.)
      m.page()?.evaluate(() => window.__fuzzErrorStacks?.at(-1)).then(stack => {
        const ours = String(stack || '').split('\n').slice(2).filter(l => !/react-dom|react\.|scheduler|cljs\.core|reagent/.test(l)).slice(0, 6).map(l => l.trim()).join(' | ');
        if (ours) entry.stack = ours;
      }).catch(() => {});
      if (text.includes('%s')) {
        Promise.all(m.args().slice(1).map(a => a.jsonValue().catch(() => '?'))).then(vals => {
          let i = 0;
          entry.details = text.replace(/%s/g, () => String(vals[i++] ?? '')).split('\n').slice(0, 1).join(' ').slice(0, 300) +
            ' ' + String(vals.slice(i).join(' ')).replace(/\s+/g, ' ').slice(0, 400);
        });
      }
    });
    // A reload with changes not yet saved asks first (beforeunload): the person leaves anyway.
    // In server mode, the live sync's messages, for a divergence's report (--frames).
    if (SERVER && flag('frames')) {
      session.frames ??= {};
      const log = session.frames[name] = [];
      page.on('websocket', ws => {
        ws.on('framesent', f => log.push(['->', Date.now(), String(f.payload).slice(0, 3000)]));
        ws.on('framereceived', f => log.push(['<-', Date.now(), String(f.payload).slice(0, 3000)]));
      });
    }
    page.on('dialog', d => (d.type() === 'beforeunload' ? d.accept() : d.dismiss()).catch(() => {}));
    page.on('popup', p => p.close().catch(() => {}));
    return {ctx, page, name};
  };
  if (SERVER) {
    const email = `fuzz-${user}@test.dev`;
    const login = async c => {
      await c.page.goto(`${SERVER}/auth/dev-login?email=${encodeURIComponent(email)}&name=Fuzz&next=${encodeURIComponent('/')}`, {timeout: 30000});
      await c.page.waitForFunction(() => window.__boards?.connected() && window.__parity?.ready?.(), null, {timeout: 30000});
    };
    session.a = await newPage('A');
    await login(session.a);
    session.b = await newPage('B');
    await login(session.b);
  } else {
    session.a = await newPage('A');
    await session.a.page.goto(servers[target].url + '/?parity=1', {timeout: 30000});
    await session.a.page.waitForFunction(() => window.__parity?.ready?.(), null, {timeout: 30000});
  }
  session.page = session.a.page;
  await settle(session.page);
  return session;
}

async function closeSession(s) {
  for (const c of [s.a, s.b]) if (c) await c.ctx.close().catch(() => {});
}

async function settle(page, {quiet = 80, max = 2500} = {}) {
  const start = Date.now();
  let last = -1;
  while (Date.now() - start < max) {
    const count = await page.evaluate(() => new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(() => resolve(window.__parity?.events.length ?? 0))))).catch(() => -2);
    if (count === last) break;
    last = count;
    await page.waitForTimeout(quiet);
  }
}

// The opening steps of a mode, not shrunk: a doc mode run starts in a fresh doc.
async function prelude(s, mode) {
  const page = s.page;
  if (mode === 'doc') {
    await createItem(page, 'Doc');
    await page.keyboard.type('Fuzz doc');
    await page.keyboard.press('Enter');
    await page.keyboard.type('First paragraph');
    await settle(page);
  }
}

async function openSidebar(page) {
  const open = page.locator('[aria-label="Open sidebar"]').first();
  if (await open.isVisible().catch(() => false)) { await open.click().catch(() => {}); await page.waitForTimeout(400); }
}

async function createItem(page, kind) {
  await openSidebar(page);
  const create = page.locator('[aria-label="Create new..."], [aria-label="Create new…"]').first();
  if (!(await create.isVisible().catch(() => false))) return false;
  await create.click({force: true}).catch(() => {});
  await page.waitForTimeout(500);
  const choice = page.getByText(kind, {exact: true}).first();
  if (!(await choice.isVisible().catch(() => false))) { await page.keyboard.press('Escape'); return false; }
  await choice.click().catch(() => {});
  await page.waitForTimeout(1200);
  await settle(page);
  return true;
}

const PANELS = {
  sidebar: ['Close sidebar', 'Open sidebar'], comments: ['Comments', 'Show comments', 'Hide comments'], history: ['Time machine', 'Close history'],
  templates: ['Template', 'Templates'], ai: ['AI', 'Ask AI', 'AI assistant'], inbox: ['Inbox'], search: ['Search'], backlinks: ['Show backlinks', 'Hide backlinks'],
  present: ['Present'], settings: null, command: null
};

async function clickLabel(page, labels) {
  for (const label of labels) {
    const at = await page.evaluate(findControlInPage, {label, nth: 0});
    if (at) { await page.mouse.click(at.x, at.y); return true; }
  }
  return false;
}

async function blockBox(page, nth) {
  return page.evaluate(n => {
    const els = [...document.querySelectorAll('[data-wc=page-viewport] [contenteditable=true] [data-block-id]')];
    if (!els.length) return null;
    const el = els[n % els.length];
    el.scrollIntoView({block: 'nearest'});
    const r = el.getBoundingClientRect();
    return {x: r.left, y: r.top, width: r.width, height: Math.min(r.height, 40)};
  }, nth);
}

async function exec(s, a) {
  const page = s.page;
  const kb = page.keyboard, mouse = page.mouse;
  switch (a.do) {
    case 'tool': {
      const loc = page.locator(`[aria-description="${a.name}"]`).first();
      if (await loc.isVisible().catch(() => false)) await loc.click({timeout: 1500}).catch(() => {});
      return;
    }
    case 'click': {
      if (a.shift) await kb.down('Shift');
      await mouse.click(a.at[0], a.at[1], {button: a.button, clickCount: a.count});
      if (a.shift) await kb.up('Shift');
      return;
    }
    case 'drag': {
      if (a.alt) await kb.down('Alt');
      if (a.shift) await kb.down('Shift');
      await mouse.move(a.from[0], a.from[1]);
      await mouse.down();
      await mouse.move(a.to[0], a.to[1], {steps: 8});
      await mouse.up();
      if (a.shift) await kb.up('Shift');
      if (a.alt) await kb.up('Alt');
      return;
    }
    case 'key': return kb.press(a.key);
    case 'type': return kb.type(a.text, {delay: 5});
    case 'control': {
      const at = await page.evaluate(findControlInPage, a);
      if (at) await mouse.click(at.x, at.y);
      return;
    }
    case 'panel': {
      if (a.which === 'settings') { await kb.press('Control+k'); await page.waitForTimeout(200); await kb.type('settings'); await page.waitForTimeout(200); await kb.press('Enter'); return; }
      if (a.which === 'command') { await kb.press('Control+k'); return; }
      await clickLabel(page, PANELS[a.which]);
      return;
    }
    case 'switch': {
      if (a.which === 'new-board') return createItem(page, 'Board');
      if (a.which === 'new-doc') return createItem(page, 'Doc');
      if (a.which === 'new-tabbed') return createItem(page, 'Tabbed folder');
      if (a.which === 'tab' || a.which === 'new-tab') {
        if (a.which === 'new-tab') {
          const add = page.locator('[data-wc=multipage-add-page]').first();
          if (!(await add.isVisible().catch(() => false))) return;
          await add.click().catch(() => {});
          await page.waitForTimeout(300);
          const board = page.locator('[data-wc=folder-new-tab]').getByText(a.k2 < 0.5 ? 'Board' : 'Doc', {exact: true}).first();
          if (await board.isVisible().catch(() => false)) await board.click().catch(() => {});
          return;
        }
        const tabs = page.locator('[data-wc=multipage-tab]');
        const n = await tabs.count();
        if (n) await tabs.nth(Math.floor(a.k * n)).click({timeout: 1500}).catch(() => {});
        return;
      }
      await openSidebar(page);
      const links = page.locator('[id^=navbar] a[href], [id^=navbar] [role=treeitem]');
      const n = await links.count();
      if (n) await links.nth(Math.floor(a.k * n)).click({timeout: 1500}).catch(() => {});
      return;
    }
    case 'resize': return page.setViewportSize({width: a.width, height: a.height});
    case 'theme': {
      await page.emulateMedia({colorScheme: a.scheme});
      return;
    }
    case 'reload': {
      await settle(page);
      // In server mode the person waits for "Changes saved" (a reload before that warns first).
      if (SERVER) {
        const saved = await page.waitForFunction(() => !window.__boards?.saving?.(), null, {timeout: 15000}).then(() => true, () => false);
        if (!saved) s.violations.push({kind: 'sync-stuck', message: 'changes still not saved 15s after the last step'});
      }
      const before = await snapshot(page);
      await page.reload({timeout: 30000});
      await page.waitForFunction(() => window.__parity?.ready?.() && (!window.__boards || window.__boards.connected()), null, {timeout: 30000});
      await settle(page, {quiet: 200});
      if (before) {
        // The open item and the items of the open board, as before the reload.
        const after = await waitSame(page, before, 4000);
        const diff = compareDigests(before, after, [before.selected]);
        if (diff) s.violations.push({kind: 'reload-lost', message: diff});
      }
      return;
    }
    case 'reset': {
      await mouse.move(5, VIEWPORT.height - 5);
      for (let i = 0; i < 3; i++) { await kb.press('Escape'); await page.waitForTimeout(60); }
      await settle(page);
      s.expectNeutral = true;
      return;
    }
    case 'wheel': {
      await mouse.move(a.x, a.y);
      if (a.ctrl) await kb.down('Control');
      await mouse.wheel(a.dx, a.dy);
      if (a.ctrl) await kb.up('Control');
      return;
    }
    case 'clickBlock': {
      const b = await blockBox(page, a.nth);
      if (!b) return;
      if (a.shift) await kb.down('Shift');
      await mouse.click(b.x + 4 + a.fx * Math.max(1, b.width - 8), b.y + 2 + a.fy * Math.max(1, b.height - 4), {clickCount: a.count});
      if (a.shift) await kb.up('Shift');
      return;
    }
    case 'rightClickBlock': {
      const b = await blockBox(page, a.nth);
      if (b) await mouse.click(b.x + 10, b.y + b.height / 2, {button: 'right'});
      return;
    }
    case 'dragBlocks': {
      const p = await blockBox(page, a.from), q = await blockBox(page, a.to);
      if (!p || !q) return;
      await mouse.move(p.x + 4 + a.fa * (p.width - 8), p.y + p.height / 2);
      await mouse.down();
      await mouse.move(q.x + 4 + a.fb * (q.width - 8), q.y + q.height / 2, {steps: 6});
      await mouse.up();
      return;
    }
    case 'slash': {
      await kb.type('/');
      await page.waitForTimeout(100);
      await kb.type(a.command, {delay: 5});
      await page.waitForTimeout(150);
      if (a.enter) await kb.press('Enter');
      return;
    }
    case 'paste': {
      await page.evaluate(({text, html}) => {
        const target = document.activeElement || document.body;
        const data = new DataTransfer();
        data.setData('text/plain', text);
        if (html) data.setData('text/html', html);
        target.dispatchEvent(new ClipboardEvent('paste', {clipboardData: data, bubbles: true, cancelable: true}));
      }, a);
      return;
    }
    case 'remote': return remote(s, a);
  }
}

// What the second client does: a person editing the same board or doc at the same time.
async function remote(s, a) {
  if (!s.b) return;
  const page = s.b.page;
  const {selected: want, url: target} = await s.a.page.evaluate(() => window.__parity.fuzz()).catch(() => ({}));
  const have = await page.evaluate(() => window.__parity.fuzz().selected).catch(() => null);
  if (want && want !== have && target) {
    await page.goto(target, {timeout: 30000});
    await page.waitForFunction(() => window.__parity?.ready?.() && window.__boards?.connected(), null, {timeout: 30000}).catch(() => {});
    await settle(page, {quiet: 200});
  }
  const st = await page.evaluate(() => window.__parity.fuzz()).catch(() => null);
  if (!st) return;
  if (st.blocks) {
    const box = await blockBox(page, Math.floor(a.k * 7));
    if (!box) return;
    if (a.what === 'undo') { await page.keyboard.press('Control+z'); return; }
    await page.mouse.click(box.x + box.width - 4, box.y + box.height / 2);
    if (a.what === 'delete') { await page.keyboard.press('Backspace'); await page.keyboard.press('Backspace'); return; }
    await page.keyboard.type(a.what === 'sticky' ? '\nremote line' : ' remote', {delay: 15});
    return;
  }
  const objects = await page.evaluate(() => window.__parity.objects()).catch(() => []);
  const some = objects.filter(o => o.window && o.window.width > 4 && o.window.x > 380 && o.window.y > 60 && o.window.x < 1200 && o.window.y < 780);
  const o = some.length ? some[Math.floor(a.k * some.length)].window : null;
  switch (a.what) {
    case 'sticky':
      await page.locator('[aria-description="Sticky note"]').first().click({timeout: 1500}).catch(() => {});
      await page.mouse.click(450 + Math.round(a.k2 * 650), 150 + Math.round(a.k3 * 550));
      await page.keyboard.type('remote', {delay: 10});
      await page.keyboard.press('Escape');
      await page.keyboard.press('Escape');
      return;
    case 'move':
      if (!o) return;
      await page.mouse.move(o.x + o.width / 2, o.y + o.height / 2);
      await page.mouse.down();
      await page.mouse.move(o.x + o.width / 2 + Math.round(a.k2 * 240 - 120), o.y + o.height / 2 + Math.round(a.k3 * 240 - 120), {steps: 6});
      await page.mouse.up();
      await page.keyboard.press('Escape');
      return;
    case 'delete':
      if (!o) return;
      await page.mouse.click(o.x + o.width / 2, o.y + o.height / 2);
      await page.keyboard.press('Delete');
      return;
    case 'type':
      if (!o) return;
      await page.mouse.dblclick(o.x + o.width / 2, o.y + o.height / 2);
      await page.keyboard.type(' rr', {delay: 10});
      await page.keyboard.press('Escape');
      await page.keyboard.press('Escape');
      return;
    case 'undo': await page.keyboard.press('Control+z'); return;
    case 'rename': return;
  }
}

// ---------------------------------------------------------------------------
// Invariants

async function snapshot(page) {
  return page.evaluate(() => { const f = window.__parity?.fuzz?.(); return f ? {selected: f.selected, digest: f.digest} : null; }).catch(() => null);
}

// The items that must agree: the folders, boards and docs, and the children of the open ones.
function relevant(digest, parents) {
  const out = {};
  for (const [id, [parent, d]] of Object.entries(digest || {})) {
    if (parents.includes(parent) || /^\[:(file|folder|multipage) /.test(d)) out[id] = d;
  }
  return out;
}

function compareDigests(a, b, parents) {
  const x = relevant(a?.digest, parents), y = relevant(b?.digest, parents);
  const diffs = [];
  // The open item and its children must be on both sides; other boards and folders only where both
  // have loaded them (a server loads a folder's items when it is opened).
  const open = id => parents.includes(id) || parents.includes((a?.digest?.[id] || b?.digest?.[id])?.[0]);
  for (const id of new Set([...Object.keys(x), ...Object.keys(y)])) {
    if (x[id] === y[id]) continue;
    if (!open(id) && (x[id] == null || y[id] == null)) continue;
    diffs.push(`${id.slice(0, 8)}: ${x[id] ?? '(missing)'} -> ${y[id] ?? '(missing)'}`);
  }
  return diffs.length ? diffs.slice(0, 4).join(' | ').slice(0, 900) + (diffs.length > 4 ? ` (+${diffs.length - 4} more)` : '') : null;
}

async function waitSame(page, before, timeout) {
  const start = Date.now();
  let after = await snapshot(page);
  while (Date.now() - start < timeout && compareDigests(before, after, [before.selected])) {
    await page.waitForTimeout(250);
    after = await snapshot(page);
  }
  return after;
}

async function check(s, a, step) {
  const page = s.page;
  const v = s.violations.splice(0);
  for (const e of s.errors.splice(0)) v.push(e);
  let o;
  try { o = await page.evaluate(observeInPage); } catch (e) { v.push({kind: 'observe', message: String(e.message).split('\n')[0]}); return v; }
  s.obs = o;
  const fz = o.fz;
  if (o.focusProblem) v.push({kind: 'focus', message: o.focusProblem});
  for (const x of o.stranded) v.push({kind: 'stranded', message: x});
  if (fz) {
    if (!fz.inputObjectLive) v.push({kind: 'stuck-editor', message: `editing ${fz.inputObject}, which is gone`});
    else if (fz.inputObject && fz.inputBoard !== fz.selected) v.push({kind: 'stuck-editor', message: `editing ${fz.inputObject} on a board that is no longer open`});
    if (fz.resizing) v.push({kind: 'stuck-drag', message: `${fz.resizing} objects still resizing after the mouse was released`});
    for (const vp of fz.viewports) {
      if (vp.staleSelected.length) v.push({kind: 'stale-selection', message: `selection names objects that are gone: ${vp.staleSelected.join(', ')}`});
      if (vp.multiselect) v.push({kind: 'stuck-drag', message: 'drag-selection rectangle left behind'});
    }
    for (const g of fz.badGeometry) v.push({kind: 'geometry', message: g});
    if (fz.inputObject && fz.inputObjectLive && !fz.historyMode) {
      const has = await page.evaluate(id => !!document.querySelector(`[id^="content-board-${id}"]`), fz.inputObject).catch(() => true);
      if (!has) v.push({kind: 'stuck-editor', message: `editing ${fz.inputObject} with no editor on screen`});
    }
  }
  if (s.expectNeutral) {
    s.expectNeutral = false;
    // (The tool is the board's: a doc leaves it be, as the original does.)
    if (fz?.tool && fz.fileType === 'board' && !/:select|:pan/.test(fz.tool)) v.push({kind: 'stuck-tool', message: `tool ${fz.tool} still active after Escape`});
    if (fz?.inputObject) v.push({kind: 'stuck-editor', message: `still editing ${fz.inputObject} after Escape`});
    if (o.menus.length) v.push({kind: 'stuck-menu', message: `menu still open after Escape: ${o.menus.join(', ')}`});
  }
  if (o.doc && fz?.blocks) {
    const d = o.doc;
    const dupIds = d.ids.filter((x, i) => d.ids.indexOf(x) !== i);
    if (dupIds.length) v.push({kind: 'doc-dup-block', message: `blocks drawn twice: ${dupIds.join(', ')}`});
    const nonTitle = d.nidx;
    if (nonTitle.some(k => !k)) v.push({kind: 'doc-node-key', message: 'a block drawn with an empty node key'});
    if (nonTitle.some(k => k.includes(' '))) v.push({kind: 'doc-node-key', message: `a block drawn with leaves of different node keys: ${nonTitle.find(k => k.includes(' '))}`});
    const dupN = nonTitle.filter((x, i) => x && nonTitle.indexOf(x) !== i);
    if (dupN.length) v.push({kind: 'doc-node-key', message: `node keys drawn twice: ${dupN.join(', ')}`});
    const badKeys = fz.blocks.filter(b => b.badKeys);
    if (badKeys.length) v.push({kind: 'doc-node-key', message: `blocks with empty node keys in the store: ${badKeys.map(b => b.id).join(', ')}`});
    const halves = fz.blocks.filter(b => /[\uD800-\uDBFF](?![\uDC00-\uDFFF])|(?<![\uD800-\uDBFF])[\uDC00-\uDFFF]/.test(b.text));
    if (halves.length) v.push({kind: 'doc-broken-char', message: `half a character (a lone surrogate) in ${halves.map(b => JSON.stringify(b.text)).join(', ').slice(0, 200)}`});
    const idxs = fz.blocks.map(b => b.idx);
    const dupIdx = idxs.filter((x, i) => idxs.indexOf(x) !== i);
    if (dupIdx.length) v.push({kind: 'doc-dup-idx', message: `blocks sharing an idx: ${dupIdx.join(', ')}`});
    // DOM and store: the text blocks the store has are drawn, in its order, with its text.
    const drawn = new Map(d.blocks.map(b => [b.id, b.text]));
    const storeText = fz.blocks.filter(b => drawn.has(b.id));
    const missing = fz.blocks.filter(b => !drawn.has(b.id) && b.tag !== 'table');
    if (missing.length) v.push({kind: 'doc-dom-store', message: `blocks in the store not drawn: ${missing.map(b => `${b.tag} ${JSON.stringify(b.text)}`).join(', ').slice(0, 300)}`});
    const storeIds = new Set(fz.blocks.map(b => b.id));
    const extra = d.blocks.slice(1).filter(b => !storeIds.has(b.id) && !b.table);
    if (extra.length && !s.b) v.push({kind: 'doc-dom-store', message: `blocks drawn that the store hasn't: ${extra.map(b => JSON.stringify(b.text)).join(', ').slice(0, 300)}`});
    // (An empty block is drawn with one space so that it has a line's height.)
    const norm = t => t.replace(/[\u00a0\u202f]/g, ' ');
    const same = (dom, stored) => norm(dom) === norm(stored) || (/^[ \u00a0\u202f]$/.test(dom) && stored === '');
    for (const b of storeText) {
      if (!same(drawn.get(b.id), b.text)) { v.push({kind: 'doc-dom-store', message: `block drawn as ${JSON.stringify(drawn.get(b.id)).slice(0, 120)} (${[...drawn.get(b.id).slice(0, 4)].map(c => c.charCodeAt(0).toString(16))}) but stored as ${JSON.stringify(b.text).slice(0, 120)}`}); break; }
    }
    const order = d.blocks.map(b => b.id).filter(id => storeIds.has(id));
    const storeOrder = fz.blocks.map(b => b.id).filter(id => drawn.has(id));
    if (order.join() !== storeOrder.join()) v.push({kind: 'doc-dom-store', message: 'blocks drawn in another order than stored'});
    // The caret: after an edit in the doc, it is in the editor and on screen.
    const editing = ['type', 'key', 'slash', 'paste', 'clickBlock'].includes(a.do) && !o.menus.length && !o.dialogs.length;
    if (editing && d.focused && !d.inEditor) v.push({kind: 'doc-caret', message: 'the editor has focus but the selection is outside it'});
    if (editing && d.focused && d.inEditor && d.caret && !d.caret.onScreen) v.push({kind: 'doc-caret', message: `the caret is off screen at ${Math.round(d.caret.x)},${Math.round(d.caret.y)}`});
    if (['type', 'paste'].includes(a.do) && !d.focused && !o.menus.length && !o.dialogs.length && s.prevDocFocused) v.push({kind: 'doc-caret', message: `typing left the editor; focus on ${o.active}`});
    s.prevDocFocused = d.focused;
  } else s.prevDocFocused = false;
  if (s.b && (a.do === 'remote' || step % 10 === 9)) {
    const diff = await converge(s);
    if (diff) v.push({kind: 'diverged', message: diff});
  }
  return v;
}

// Both clients agree on the open board or doc (after waiting for the sync to be quiet).
async function converge(s) {
  const [pa, pb] = [s.a.page, s.b.page];
  const sel = (await snapshot(pa))?.selected;
  const selB = (await snapshot(pb))?.selected;
  if (!sel || sel !== selB) return null;
  // Only while both have it open: a client on a card's task page, say, reads the board's changes
  // when it is back on it (it hears that it changed, not what).
  const watching = page => page.evaluate(id => (window.__boards.openRooms?.() ?? [id]).includes(id), sel).catch(() => true);
  const [wa, wb] = [await watching(pa), await watching(pb)];
  if (!wa || !wb) return null;
  let diff = null;
  for (let i = 0; i < 40; i++) {
    await pa.waitForTimeout(250);
    const [x, y] = [await snapshot(pa), await snapshot(pb)];
    diff = compareDigests(x, y, [sel]);
    if (!diff) return null;
  }
  // What each client's live sync holds of the items that differ.
  const ids = [...diff.matchAll(/(?:^| [|] )([0-9a-f]{8}):/g)].map(m => m[1]);
  const held = async page => page.evaluate(prefixes => {
    const f = window.__parity.fuzz();
    return prefixes.map(p => { const id = Object.keys(f.digest).find(k => k.startsWith(p)); return id ? p + ' ' + JSON.stringify(window.__boards.syncState(id)) : p; }).join(', ');
  }, ids).catch(() => '');
  if (s.frames) {
    const t0 = Math.min(...Object.values(s.frames).flat().map(f => f[1]));
    for (const [who, frames] of Object.entries(s.frames))
      for (const [dir, t, text] of frames)
        if (ids.some(id => text.includes(id)) || /"type":"(rooms|opened|changed|resync)"/.test(text)) log(`  ${who} ${dir} +${t - t0}ms ${text.slice(0, 1500)}`);
  }
  return `clients A and B disagree on the open item: ${diff} [sync A: ${await held(pa)}; B: ${await held(pb)}]`;
}

// At the end of a server run: a fresh load (what the server holds) agrees with both clients.
async function serverTruth(s) {
  const {selected: sel, url} = await s.a.page.evaluate(() => window.__parity.fuzz()).catch(() => ({}));
  if (!sel || !url) return null;
  const page = await s.b.ctx.newPage();
  try {
    await page.goto(url, {timeout: 30000});
    await page.waitForFunction(id => window.__parity?.ready?.() && window.__boards?.connected() && window.__parity.fuzz().selected === id, sel, {timeout: 30000});
    await settle(page, {quiet: 300});
    const fresh = await waitSame(page, await snapshot(s.a.page), 5000);
    const diff = compareDigests(await snapshot(s.a.page), fresh, [sel]);
    return diff ? `client A and a fresh load disagree: ${diff}` : null;
  } finally { await page.close(); }
}

// ---------------------------------------------------------------------------
// Runs

// (A node key or block id named in a doc's message is new on each run: the message stops before them.)
const signature = v => v.kind + ': ' + v.message.replace(/^((?:node keys drawn twice|blocks with empty node keys in the store|a block drawn with leaves of different node keys): ).*/, '$1').replace(/[0-9a-f]{8}-[0-9a-f-]{27}/g, '<id>').replace(/-?\d+(\.\d+)?/g, 'N').slice(0, 120);

// Plays `actions` (or makes `steps` of them when null) in a fresh session; answers the first
// failure {step, violations} and the actions played.
async function play(browser, seed, mode, actions, {steps = STEPS, target = TARGET, trace = false, user} = {}) {
  const r = rng(seed);
  const s = await openSession(browser, seed, {target, user: user ?? `${seed}-${Date.now().toString(36)}`});
  s.violations = [];
  const played = [];
  try {
    await prelude(s, mode === 'mixed' ? (r.chance(0.3) ? 'doc' : 'board') : mode);
    let first = await check(s, {do: 'start'}, -1);
    if (first.length) return {step: -1, violations: first, played};
    const n = actions ? actions.length : steps;
    for (let i = 0; i < n; i++) {
      if (!actions) s.controls = await s.page.evaluate(controlsInPage).catch(() => []);
      const a = actions ? actions[i] : await generate(r, s.page, mode, s);
      played.push(a);
      if (trace) log(`  ${i}: ${describeAction(a)}`);
      try { await exec(s, a); } catch (e) { s.violations.push({kind: 'action', message: `${a.do} failed: ${String(e.message).split('\n')[0]}`}); }
      await settle(s.page);
      const v = await check(s, a, i);
      if (v.length) {
        if (flag('dump')) await dump(s, `step ${i}`);
        return {step: i, violations: v, played};
      }
    }
    if (s.b) {
      const diff = await serverTruth(s);
      if (diff) return {step: n, violations: [{kind: 'diverged', message: diff}], played};
    }
    return null;
  } finally { await closeSession(s); }
}

// What a person sees of the UI's state, for --compare: the tools and controls on screen, open menus
// and dialogs, what has focus, and whether a text editor is open.
function seenInPage() {
  const visible = el => { const r = el.getBoundingClientRect(); return r.width > 0 && r.height > 0 && getComputedStyle(el).visibility !== 'hidden'; };
  return {
    controls: [...new Set([...document.querySelectorAll('[aria-description]')].filter(visible).map(e => e.getAttribute('aria-description')))].sort().join(' | '),
    menus: [...document.querySelectorAll('[role=menu], [role=listbox], [role=dialog]')].filter(visible).length,
    editors: document.querySelectorAll('[id^=content-board-]').length,
    focus: document.activeElement === document.body ? 'body' : (document.activeElement?.tagName.toLowerCase() + (document.activeElement?.id?.startsWith('content-board-') ? '#editor' : ''))
  };
}

// --replay <file> --compare: plays the steps on the original and on ours side by side and prints
// where what a person sees differs, with screenshots of both at the end (in parity/out-fuzz/).
async function compare(browser, saved) {
  const sessions = {};
  for (const target of ['reference', 'next']) {
    sessions[target] = await openSession(browser, saved.seed, {target});
    sessions[target].violations = [];
    await prelude(sessions[target], saved.mode === 'mixed' ? 'board' : saved.mode);
  }
  const seen = async () => Object.fromEntries(await Promise.all(Object.entries(sessions).map(async ([t, s]) => [t, await s.page.evaluate(seenInPage).catch(e => ({error: String(e)}))])));
  for (const [i, a] of saved.actions.entries()) {
    for (const s of Object.values(sessions)) { await exec(s, a).catch(() => {}); await settle(s.page); }
    const now = await seen();
    const diffs = Object.keys(now.next).filter(k => JSON.stringify(now.next[k]) !== JSON.stringify(now.reference[k]));
    log(`${i}: ${describeAction(a)}`);
    for (const k of diffs) log(`    ${k}: original ${JSON.stringify(now.reference[k])}\n    ${' '.repeat(k.length)}  ours     ${JSON.stringify(now.next[k])}`);
  }
  for (const [t, s] of Object.entries(sessions)) {
    await s.page.screenshot({path: path.join(OUT, `compare-${t}.png`)});
    await closeSession(s);
  }
  log(`screenshots: ${path.join(OUT, 'compare-reference.png')}, ${path.join(OUT, 'compare-next.png')}`);
}

// --dump: a screenshot and an outline of the doc editor (or the focused part of the page) at a failure.
async function dump(s, label) {
  const file = path.join(OUT, `dump-${Date.now().toString(36)}.png`);
  await s.page.screenshot({path: file}).catch(() => {});
  const outline = await s.page.evaluate(() => {
    const root = document.querySelector('[data-wc=page-viewport] [contenteditable=true]') || document.activeElement || document.body;
    const out = [];
    const walk = (n, d) => {
      if (n.nodeType === 3) { if (n.data.trim() || n.data.length) out.push(' '.repeat(d) + JSON.stringify(n.data)); return; }
      if (n.nodeType !== 1 || d > 30 || out.length > 300) return;
      const attrs = [...n.attributes].filter(x => /^(data-|contenteditable|role|aria-label)/.test(x.name)).map(x => `${x.name}=${x.value}`).join(' ');
      out.push(' '.repeat(d) + n.tagName.toLowerCase() + (attrs ? ' ' + attrs : ''));
      for (const c of n.childNodes) walk(c, d + 1);
    };
    walk(root, 0);
    return out.join('\n');
  }).catch(e => String(e));
  log(`--- dump at ${label}: ${file}\n${outline}\n--- store: ${JSON.stringify(s.obs?.fz?.blocks ?? null)}`);
}

// Shortest sub-sequence that still fails the same way (delta debugging, chunks then single steps).
async function shrink(browser, seed, mode, actions, sig) {
  const deadline = Date.now() + SHRINK_TIME;
  const fails = async cand => {
    if (Date.now() > deadline) return false;
    const res = await play(browser, seed, mode, cand).catch(e => ({step: 0, violations: [{kind: 'crash', message: String(e.message)}]}));
    return res && res.violations.some(v => signature(v) === sig) ? res : null;
  };
  let cur = actions;
  let size = Math.max(1, Math.floor(cur.length / 2));
  while (size >= 1 && Date.now() < deadline) {
    let removed = false;
    for (let i = 0; i + size <= cur.length && Date.now() < deadline; ) {
      const cand = [...cur.slice(0, i), ...cur.slice(i + size)];
      const res = cand.length ? await fails(cand) : null;
      if (res) { cur = cand.slice(0, res.step + 1); removed = true; } else i += size;
    }
    if (!removed) size = Math.floor(size / 2);
  }
  return cur;
}

function report(name, seed, mode, result, minimal) {
  log(`\nFAIL ${name} (seed ${seed}, mode ${mode}${SERVER ? ', server' : ''}) at step ${result.step}:`);
  for (const v of result.violations) log(`  [${v.kind}] ${v.message}${v.details ? `\n      ${v.details}` : ''}${v.stack ? `\n      at ${v.stack}` : ''}`);
  log(`  minimal reproduction (${minimal.length} steps):`);
  minimal.forEach((a, i) => log(`    ${i}: ${describeAction(a)}`));
}

async function main() {
  await mkdir(OUT, {recursive: true});
  if (!SERVER) {
    servers = await startTargets(flag('compare') ? ['reference', 'next'] : TARGET === 'reference' ? ['reference'] : ['next']);
    fixture = await readFile(path.join(ROOT, 'parity/fixtures/basic.json'), 'utf8');
  }
  const browser = await launchBrowser();
  let failures = 0;
  const seen = new Map();
  try {
    if (opt('replay') && flag('compare')) {
      await compare(browser, JSON.parse(await readFile(opt('replay'), 'utf8')));
      return;
    }
    if (opt('replay')) {
      const saved = JSON.parse(await readFile(opt('replay'), 'utf8'));
      const res = await play(browser, saved.seed, saved.mode, saved.actions, {trace: TRACE});
      if (res) {
        let minimal = saved.actions.slice(0, res.step + 1);
        // --shrink-replay: shrink it further (e.g. a sequence saved with --no-shrink), into <file>.min.json.
        if (flag('shrink-replay') && minimal.length > 1) {
          minimal = await shrink(browser, saved.seed, saved.mode, minimal, signature(res.violations[0]));
          await writeFile(opt('replay').replace(/\.json$/, '') + '.min.json', JSON.stringify({...saved, actions: minimal, violations: res.violations}, null, 1));
        }
        report('replay', saved.seed, saved.mode, res, minimal);
        failures++;
      }
      else log(`replay of ${opt('replay')}: no failure on ${TARGET}`);
      return;
    }
    for (let seed = FIRST; seed < FIRST + SEEDS; seed++) {
      const modes = MODE === 'all' ? ['board', 'doc'] : [MODE];
      for (const mode of modes) {
        const started = Date.now();
        let res;
        try { res = await play(browser, seed, mode, null, {trace: TRACE}); }
        catch (e) { log(`skip seed ${seed} ${mode}: the run itself broke: ${String(e.message).split('\n')[0]}`); continue; }
        if (!res) { log(`ok   seed ${seed} ${mode} (${((Date.now() - started) / 1000).toFixed(0)}s)`); continue; }
        failures++;
        const sig = signature(res.violations[0]);
        const steps = res.played.slice(0, res.step + 1);
        const name = `${SERVER ? 'server-' : ''}${mode}-${seed}`;
        let minimal = steps;
        if (seen.has(sig)) { log(`FAIL seed ${seed} ${mode}: same as ${seen.get(sig)}: ${sig}`); continue; }
        seen.set(sig, name);
        if (SHRINK && steps.length > 1) minimal = await shrink(browser, seed, mode, steps, sig);
        report(name, seed, mode, res, minimal);
        await writeFile(path.join(OUT, name + '.json'), JSON.stringify({seed, mode, server: !!SERVER, signature: sig, violations: res.violations, actions: minimal, full: steps}, null, 1));
      }
    }
  } finally {
    await browser.close();
    for (const s of Object.values(servers || {})) s.close?.();
  }
  log(failures ? `\n${failures} failing run(s), ${seen.size} distinct` : '\nall runs passed');
  process.exitCode = failures ? 1 : 0;
}

await main();
