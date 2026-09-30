#!/usr/bin/env node
// The atomic class table of the original stylesheet: every `us-<hash>` class
// with its declarations, selector variant and media condition.
//
//   node tools/css-table.mjs "us-095ad1d2 us-4c8942f4"   readable form of a class list
//   node tools/css-table.mjs --edn                        regenerate src/cljs/uni/classes.edn (for the css macro)
import {readFile, writeFile} from 'node:fs/promises';
import path from 'node:path';

const ROOT = path.resolve(new URL('..', import.meta.url).pathname);
const CSS = path.join(ROOT, 'public/s/css/bundle.min_606de02d69b065c57278f77c2b243cf7.css');
const CLASS = /\.(us-[0-9a-f]{8})(?![\w-])/g;

// Splits a (minified) stylesheet into rules, tracking enclosing @media/@supports.
function* rules(css, context = []) {
  let i = 0;
  while (i < css.length) {
    const open = css.indexOf('{', i);
    if (open < 0) return;
    const prelude = css.slice(i, open).trim();
    let depth = 1, j = open + 1;
    while (depth && j < css.length) { if (css[j] === '{') depth++; else if (css[j] === '}') depth--; j++; }
    const inner = css.slice(open + 1, j - 1);
    if (prelude.startsWith('@layer') || prelude.startsWith('@media') || prelude.startsWith('@supports') || prelude.startsWith('@container')) {
      yield* rules(inner, prelude.startsWith('@layer') ? context : [...context, prelude]);
    } else if (!prelude.startsWith('@')) {
      yield {selector: prelude, body: inner, at: context};
    }
    i = j;
  }
}

function declarations(body) {
  const out = [];
  let depth = 0, start = 0;
  for (let i = 0; i <= body.length; i++) {
    const c = body[i];
    if (c === '(') depth++; else if (c === ')') depth--;
    if ((c === ';' || i === body.length) && depth === 0) {
      const decl = body.slice(start, i).trim();
      if (decl) { const k = decl.indexOf(':'); out.push([decl.slice(0, k).trim(), decl.slice(k + 1).trim()]); }
      start = i + 1;
    }
  }
  return out;
}

let cached;
// The class the css macro picks for a single declaration: among purely atomic
// classes (one rule, one declaration), the one the original bundle uses most.
// Keep in sync with :single in src/cljs/uni/core.clj.
function defaults(byClass, usage) {
  const best = new Map();
  for (const [cls, entries] of byClass) {
    if (entries.length !== 1 || entries[0].decls.length !== 1) continue;
    const {variant, media, decls: [[p, v]]} = entries[0];
    const key = JSON.stringify([variant, media, p, v.replace(/(^|[\s(,])(-?)0\.(\d)/g, '$1$2.$3')]);
    const cur = best.get(key);
    const [n, m] = [usage.get(cls) || 0, usage.get(cur) || 0];
    if (!cur || n > m || (n === m && cls < cur)) best.set(key, cls);
  }
  return best;
}

export async function cssTable() {
  if (cached) return cached;
  const css = await readFile(CSS, 'utf8');
  const byClass = new Map(), tokens = new Map();
  for (const {selector, body, at} of rules(css)) {
    for (const [prop, value] of declarations(body)) {
      const m = prop.match(/^--us-(.+)-([0-9a-f]{8})$/);
      if (m) tokens.set(m[1], prop);
    }
    for (const sel of selector.split(/,(?![^(]*\))/)) {
      const classes = [...sel.matchAll(CLASS)].map(m => m[1]);
      if (!classes.length) continue;
      const subject = classes.at(-1);
      // Only atomic rules: the subject class ends the compound selector (possibly with pseudo/attribute suffix).
      const variant = sel.replace(`.${subject}`, '&');
      if (!byClass.has(subject)) byClass.set(subject, []);
      byClass.get(subject).push({variant: variant === '&' ? null : variant, media: at.length ? at.join(' ') : null, decls: declarations(body)});
    }
  }
  const bundle = await readFile(path.join(ROOT, 'src/recovered/main.js'), 'utf8');
  const usage = new Map();
  for (const m of bundle.matchAll(/us-[0-9a-f]{8}/g)) usage.set(m[0], (usage.get(m[0]) || 0) + 1);
  return (cached = {byClass, tokens, usage, defaults: defaults(byClass, usage)});
}

const TOKEN = /var\(--us-([\w-]+)-([0-9a-f]{8})\)/g;
function readableValue(value) {
  if (/^[a-z-]+$/.test(value)) return `:${value}`;
  if (/^-?\d+(\.\d+)?$/.test(value)) return value;
  const tokenOnly = value.match(/^var\(--us-([\w-]+)-[0-9a-f]{8}\)$/);
  if (tokenOnly) return `(v :${tokenOnly[1]})`;
  return JSON.stringify(value.replace(TOKEN, (_, name) => `var(--${name})`));
}

// A class list as (css {...}); variants/media nest under their selector.
export function describeClasses(table, classList) {
  const groups = new Map();
  const unknown = [];
  for (const cls of classList.trim().split(/\s+/)) {
    const entries = table.byClass.get(cls);
    if (!entries) { unknown.push(cls); continue; }
    // Anything the macro would not pick by default is pinned by name: named
    // style groups and duplicates of an atomic declaration.
    if (entries.length > 1 || entries[0].decls.length > 1) unknown.push(cls);
    else {
      const {variant, media, decls: [[p, v]]} = entries[0];
      const key = JSON.stringify([variant, media, p, v.replace(/(^|[\s(,])(-?)0\.(\d)/g, '$1$2.$3')]);
      if (table.defaults && table.defaults.get(key) !== cls) unknown.push(cls);
    }
    for (const {variant, media, decls} of entries) {
      const key = [media, variant].filter(Boolean).join(' ');
      if (!groups.has(key)) groups.set(key, []);
      groups.get(key).push(...decls.map(([p, v]) => `:${p} ${readableValue(v)}`));
    }
  }
  if (!groups.size) return null;
  // Flat pairs keep declaration (and so class) order; variant groups nest as a map,
  // or a vector when they are too long for an ordered map literal.
  const parts = [];
  for (const [key, decls] of groups) {
    const body = decls.join(' ');
    parts.push(key ? `${JSON.stringify(key)} ${decls.length > 8 ? `[${body}]` : `{${body}}`}` : body);
  }
  return `(css ${parts.join(' ')}${unknown.length ? ` ${JSON.stringify(unknown.join(' '))}` : ''})`;
}

// Conflict keys the original registered for each class ($W.Z calls): which
// property key a class sets, and which longhand keys it clears.
export async function conflictTable() {
  const src = await readFile(path.join(ROOT, 'src/recovered/main.js'), 'utf8');
  const conflicts = new Map();
  const re = /\$W\.Z\("([^"]+)", -?\d+, function \(\) \{\s*return new \$W\.G\(null, \d+, 5, \$W\.H, \[([\s\S]*?)\], null\);/g;
  // Also the compact form: new $W.G(null, n, 5, $W.H, ("[]|a us-x []|b us-y").split(" "), null)
  const splitRe = /\$W\.Z\("([^"]+)", -?\d+, function \(\) \{\s*return new \$W\.G\(null, \d+, 5, \$W\.H, \("([^"]*)"\)\.split\(" "\), null\);/g;
  for (const m of src.matchAll(splitRe)) {
    const items = m[2].split(' ');
    for (let i = 0; i < items.length; i += 2) conflicts.set(items[i + 1], {key: items[i], cleared: []});
  }
  for (const m of src.matchAll(re)) {
    // Keys of selector blocks are single-quoted with embedded double quotes:
    // '["\x26:hover"]|background-color'.
    const unescape = t => t.replace(/\\x([0-9a-f]{2})/gi, (_, h) => String.fromCharCode(parseInt(h, 16))).replace(/\\(.)/g, '$1');
    const items = [...m[2].matchAll(/'((?:[^'\\]|\\.)*)'|"((?:[^"\\]|\\.)*)"|null/g)]
      .map(x => (x[1] ?? x[2]) != null ? unescape(x[1] ?? x[2]) : null);
    let cleared = [];
    for (let i = 0; i < items.length; i += 2) {
      const [key, cls] = [items[i], items[i + 1]];
      if (cls === null) { cleared.push(key); continue; }
      conflicts.set(cls, {key, cleared});
      cleared = [];
    }
  }
  return conflicts;
}

// EDN for the ClojureScript css macro: {:classes {"us-…" [[variant media [[prop value] …]] …]} :tokens {"name" "--us-name-hash"}}
async function writeEdn() {
  const table = await cssTable();
  const str = s => (s == null ? 'nil' : JSON.stringify(s));
  const classes = [...table.byClass].map(([cls, entries]) =>
    ` ${str(cls)} [${entries.map(e => `[${str(e.variant)} ${str(e.media)} [${e.decls.map(([p, v]) => `[${str(p)} ${str(v)}]`).join(' ')}]]`).join(' ')}]`);
  const tokens = [...table.tokens].map(([name, prop]) => ` ${str(name)} ${str(prop)}`);
  // How often the original bundle uses each class, to pick among duplicates.
  const bundle = await readFile(path.join(ROOT, 'src/recovered/main.js'), 'utf8');
  const usage = new Map();
  for (const m of bundle.matchAll(/us-[0-9a-f]{8}/g)) usage.set(m[0], (usage.get(m[0]) || 0) + 1);
  // Class lists the original registered together (e.g. width+height from one size helper).
  const compounds = new Set();
  for (const m of bundle.matchAll(/\$W\.Z\("(us-[0-9a-f]{8}(?: us-[0-9a-f]{8})+)"/g)) compounds.add(m[1]);
  const compoundsEdn = [...compounds].map(c => ` ${str(c)}`);
  const usageEdn = [...usage].filter(([c]) => table.byClass.has(c)).map(([c, n]) => ` ${str(c)} ${n}`);
  const conflicts = [...await conflictTable()].map(([cls, {key, cleared}]) => ` ${str(cls)} [${str(key)} [${cleared.map(str).join(' ')}]]`);
  const out = `;; Generated by tools/css-table.mjs from the original stylesheet and bundle. Do not edit.\n{:classes\n{${classes.join('\n')}}\n:tokens\n{${tokens.join('\n')}}\n:conflicts\n{${conflicts.join('\n')}}\n:usage\n{${usageEdn.join('\n')}}\n:compounds\n[${compoundsEdn.join('\n')}]}\n`;
  const file = path.join(ROOT, 'src/cljs/uni/classes.edn');
  await writeFile(file, out);
  console.log('wrote', path.relative(ROOT, file), table.byClass.size, 'classes', table.tokens.size, 'tokens', conflicts.length, 'conflict entries');
}

if (import.meta.url === `file://${process.argv[1]}`) {
  if (process.argv[2] === '--edn') await writeEdn();
  else console.log(describeClasses(await cssTable(), process.argv.slice(2).join(' ')));
}
