#!/usr/bin/env node
// Reading aid for porting: the recovered bundle with keyword names inlined.
//
//   node tools/oracle.mjs annotate          write .cache/annotated/main.js (keyword refs shown as «:ns/name»)
//   node tools/oracle.mjs event <id>        registration + handler source for an event, e.g. board.viewport.state/zoom-in
//   node tools/oracle.mjs sub <id>          registration + source for a subscription
//   node tools/oracle.mjs ns <namespace>     all registrations in a namespace, with handler and helper source
//   node tools/oracle.mjs tree <ident> [n]   a definition plus the app functions it references (n defs, default 30)
//   node tools/oracle.mjs def <ident>       source of a minified top-level definition, e.g. $W.Fn or gHa
//   node tools/oracle.mjs kw <ident>        keyword bound to a minified identifier
//   node tools/oracle.mjs name <ident>      event/sub id registered for a minified function
//   node tools/oracle.mjs uses <keyword>    lines that reference a keyword, e.g. :board.viewport.state/zoom
import {readFile, writeFile, mkdir, stat} from 'node:fs/promises';
import path from 'node:path';

const ROOT = path.resolve(new URL('..', import.meta.url).pathname);
const SOURCE = path.join(ROOT, 'src/recovered/main.js');
const CACHE = path.join(ROOT, '.cache/annotated');
const ANNOTATED = path.join(CACHE, 'main.js');
const INDEX = path.join(CACHE, 'keywords.json');

async function fresh(target) {
  try { return (await stat(target)).mtimeMs >= (await stat(SOURCE)).mtimeMs; } catch { return false; }
}

// cljs.core functions as they appear minified in this build (confirmed from use
// in src/bridge.js and context). Shown with a ʹ suffix to mark them as aliases.
const CORE = [
  ['$W.He.B(', 'get-inʹ('], ['$W.Ie(', 'assoc-inʹ('], ['$W.Hk.G(', 'update-inʹ('], ['$W.Hk.O(', 'update-inʹ('], ['$W.Hk.W(', 'update-inʹ('], ['$W.Je.G(', 'updateʹ('], ['$W.Je.O(', 'updateʹ('], ['$W.ce.B(', 'dissocʹ('], ['$W.E(', 'destructureʹ('], ['$W.z.B(', 'getʹ('], ['$W.z.G(', 'getʹ('], ['$W.O.G(', 'assocʹ('], ['$W.O.I(', 'assocʹ('],
  ['$W.u.B(', '=ʹ('], ['$W.Td.B(', 'swap!ʹ('], ['$W.Td.G(', 'swap!ʹ('], ['$W.Td.O(', 'swap!ʹ('], ['$W.Kc(', 'reset!ʹ('],
  ['$W.Ue.I(', 'pr-strʹ('], ['$W.Pg(', 'clj->jsʹ('], ['$W.Id.F(', 'keywordʹ('], ['$W.Xd(', 'uuidʹ('],
  ['$W.M.F(', 'strʹ('], ['$W.ld(', 'valsʹ('], ['$W.W.I(', 'subʹ('], ['$W.W(', 'subʹ('], ['$W.Qr(', 'reg-eventʹ('],
  ['$W.as(', 'reg-subʹ('], ['$W.V.B(', 'dispatchʹ('], ['$W.V.G(', 'dispatchʹ('], ['$W.V.O(', 'dispatchʹ('], ['$W.V(', 'dispatchʹ('],
  ['$W.Wr(', 'dispatch-syncʹ('], ['$W.fu.I(', 'dispatch-nextʹ('], ['$W.fu(', 'dispatch-nextʹ('], ['$W.X(', '<subʹ('],
  ['$W.D,', 'EMPTY_MAP,'], ['$W.Vc,', 'EMPTY_VEC,'], ['$W.D)', 'EMPTY_MAP)'], ['$W.Vc)', 'EMPTY_VEC)'], ['$W.l(', 'derefʹ(']
];

async function build() {
  const src = await readFile(SOURCE, 'utf8');
  const shared = await readFile(path.join(ROOT, 'src/recovered/shared.js'), 'utf8');
  const keywords = {};
  const re = /(?:^|\s|,)((?:\$W\.)?[$A-Za-z_][$\w]*) = new \$W\.A\((?:null|"[^"]*"), "[^"]*", "([^"]*)", -?\d+\)/gm;
  // Keywords shared by all modules are defined in shared.js; only their $W.* exports are visible to main.
  for (const m of shared.matchAll(re)) if (m[1].startsWith('$W.')) keywords[m[1]] = m[2];
  for (const m of src.matchAll(re)) keywords[m[1]] = m[2];
  const idents = Object.keys(keywords).sort((a, b) => b.length - a.length);
  const escape = s => s.replace(/[$.]/g, c => '\\' + c);
  const pattern = new RegExp('(?<![\\w$.])(' + idents.map(escape).join('|') + ')(?![\\w$])', 'g');
  const lines = src.split('\n').map(line => {
    if (/= new \$W\.A\(/.test(line)) return line;
    // Only rewrite code, never the contents of string literals.
    return line.split(/("(?:[^"\\]|\\.)*")/).map((part, i) => {
      if (i % 2) return part;
      part = part.replace(pattern, id => `«:${keywords[id]}»`);
      for (const [from, to] of CORE) part = part.split(from).join(to);
      return part;
    }).join('');
  });
  await mkdir(CACHE, {recursive: true});
  await writeFile(ANNOTATED, lines.join('\n'));
  await writeFile(INDEX, JSON.stringify(keywords));
  return {keywords, lines};
}

async function load() {
  if (await fresh(ANNOTATED)) {
    return {keywords: JSON.parse(await readFile(INDEX, 'utf8')), lines: (await readFile(ANNOTATED, 'utf8')).split('\n')};
  }
  return build();
}

// Prints a top-level definition plus its arity methods (`f.B = function ...`),
// stopping at the next unrelated top-level statement.
function block(lines, start, ident, max = 400) {
  const own = ident ? new RegExp(`^  (\\$W\\.)?${ident.replace(/^\$W\./, '').replace(/[$.]/g, c => '\\' + c)}\\.`) : null;
  const out = [`${start + 1}: ${lines[start]}`];
  for (let i = start + 1; i < lines.length && out.length < max; i++) {
    const line = lines[i];
    if (/^  \S/.test(line) && !/^  [})\]]/.test(line) && !(own && own.test(line))) break;
    out.push(`${i + 1}: ${line}`);
  }
  return out.join('\n');
}

function findDef(lines, ident) {
  const esc = ident.replace(/[$.]/g, c => '\\' + c);
  // Prefer definitions at the top level of the application closure (2-space indent).
  const top = new RegExp(`^  (var )?${esc} = |^  function ${esc}\\(|^  var .*[, ]${esc} = `);
  const any = new RegExp(`^\\s*(var )?${esc} = |^\\s*function ${esc}\\(|[,\\s]${esc} = function`);
  let i = lines.findIndex(l => top.test(l));
  if (i < 0) i = lines.findIndex(l => any.test(l));
  return i < 0 ? `no definition found for ${ident}` : block(lines, i, ident);
}

const [cmd, arg] = process.argv.slice(2);
const {keywords, lines} = cmd === 'annotate' ? await build() : await load();

// Minified function identifiers registered as events or subscriptions.
const registered = {};
for (const line of lines) {
  const m = line.match(/(reg-event|reg-sub)ʹ\(«:([^»]+)», ([$\w.]+)/);
  if (m && m[3] !== 'function') registered[m[3]] = `${m[1] === 'reg-event' ? 'event' : 'sub'} :${m[2]}`;
}
// Appends a legend naming registered functions referenced in `text`.
function legend(text) {
  const seen = [...new Set(text.match(/[$\w.]+/g) || [])].filter(id => registered[id]);
  return seen.length ? text + '\n\n-- referenced --\n' + seen.map(id => `${id} = ${registered[id]}`).join('\n') : text;
}

if (cmd === 'annotate') console.log('wrote', path.relative(ROOT, ANNOTATED));
else if (cmd === 'kw') console.log(keywords[arg] ?? keywords['$W.' + arg] ?? 'not a keyword');
else if (cmd === 'def') console.log(legend(findDef(lines, arg)));
else if (cmd === 'ns') {
  // Every registration (event, sub, hook) in namespace `arg`, then the source of each
  // registered function and of the unregistered helpers they call directly.
  const APP_START = 166000, topDefs = new Map();
  lines.forEach((l, i) => {
    if (i < APP_START) return;
    const m = l.match(/^  (?:var )?([$\w.]+) = (?:function|\(function)/) || l.match(/^  function ([$\w]+)\(/);
    if (m && !topDefs.has(m[1])) topDefs.set(m[1], i);
  });
  const prefix = `«:${arg}/`;
  const regs = [];
  lines.forEach((l, i) => {
    if (l.includes(prefix) && /^  (reg-eventʹ|reg-subʹ|ds\(|[$\w]+\.J\(null)/.test(l)) regs.push(i);
  });
  const shown = new Set(), out = [];
  const show = (id, note) => {
    if (shown.has(id) || !topDefs.has(id)) return;
    shown.add(id);
    const text = block(lines, topDefs.get(id), id, 120);
    out.push((note ? `// ${note}\n` : '') + text);
    return text;
  };
  const ownRegs = new Set(Object.entries(registered).filter(([, v]) => v.includes(':' + arg + '/')).map(([k]) => k));
  console.log(`== ${regs.length} registrations in ${arg}\n` + regs.map(i => `${i + 1}: ${lines[i].trim().slice(0, 300)}`).join('\n'));
  for (const id of ownRegs) {
    const text = show(id, `${id} = ${registered[id]}`);
    for (const ref of new Set(text?.match(/(?<![«\w$])(?:\$W\.)?[$A-Za-z_][$\w]*(?![\w$»ʹ])/g) || []))
      if (!registered[ref]) show(ref, 'helper');
  }
  console.log('\n' + legend(out.join('\n\n')));
}
else if (cmd === 'tree') {
  // The definition of `arg` plus every application function it references,
  // transitively (breadth-first), skipping cljs.core (shared.js) and large bodies.
  const limit = Number(process.argv[4] || 30), APP_START = 166000;
  const topDefs = new Map();
  lines.forEach((l, i) => {
    if (i < APP_START) return;
    const m = l.match(/^  (?:var )?([$\w.]+) = (?:function|\(function)/) || l.match(/^  function ([$\w]+)\(/);
    if (m && !topDefs.has(m[1])) topDefs.set(m[1], i);
  });
  const queue = [arg], seen = new Set(), out = [];
  while (queue.length && out.length < limit) {
    const id = queue.shift();
    if (seen.has(id) || !topDefs.has(id)) continue;
    seen.add(id);
    const text = block(lines, topDefs.get(id), id, 150);
    out.push((registered[id] ? `// ${id} = ${registered[id]}\n` : '') + text);
    for (const ref of new Set(text.match(/(?<![«\w$])(?:\$W\.)?[$A-Za-z_][$\w]*(?![\w$»ʹ])/g) || [])) if (!seen.has(ref) && topDefs.has(ref)) queue.push(ref);
  }
  console.log(out.join('\n\n'));
}
else if (cmd === 'name') console.log(registered[arg] ?? registered['$W.' + arg] ?? keywords[arg] ?? 'unregistered');
else if (cmd === 'uses') {
  const needle = `«${arg.startsWith(':') ? arg : ':' + arg}»`;
  lines.forEach((l, i) => l.includes(needle) && console.log(`${i + 1}: ${l.trim().slice(0, 240)}`));
} else if (cmd === 'event' || cmd === 'sub') {
  const reg = cmd === 'event' ? 'reg-eventʹ(' : 'reg-subʹ(';
  const needle = `${reg}«:${arg.replace(/^:/, '')}», `;
  const i = lines.findIndex(l => l.includes(needle));
  if (i < 0) { console.log(`no ${cmd} registration for ${arg}`); process.exit(1); }
  const line = lines[i].trim();
  console.log(`${i + 1}: ${line}\n`);
  const [, fn, deps] = line.slice(line.indexOf(needle) + needle.length).match(/^([$\w.]+)(?:, ([$\w.]+))?/) || [];
  let text = fn && !fn.startsWith('function') ? findDef(lines, fn) : '';
  if (deps && deps !== 'null') text += '\n\n-- deps --\n' + findDef(lines, deps);
  console.log(legend(text));
} else {
  console.log(process.argv.slice(1).join(' ').includes('help') ? '' : 'unknown command');
  console.log(await readFile(new URL(import.meta.url), 'utf8').then(s => s.split('\n').slice(1, 10).join('\n')));
}
