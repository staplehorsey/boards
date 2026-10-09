#!/usr/bin/env node
// Keeps the client's colors on the theme tokens, so every surface follows the
// color mode (whimsy, light, dark, system):
//  1. every var(--us-…) the client names is a token the stylesheet defines
//     (a misspelt or made-up token silently falls back, usually to a
//     light-mode literal);
//  2. no file gains literal colors (#hex, rgb(), oklch(), hsl(), white, black)
//     outside `css` (whose declarations are the original's own classes):
//     tools/theme-baseline.json holds each file's count, which may only go
//     down. Drawing code (the canvas, exports, color models) keeps literal
//     colors; use a token for anything shown as chrome or a panel.
//
//   node tools/lint-theme.mjs            check
//   node tools/lint-theme.mjs --update   lower the baseline to the current counts
import {readFileSync, readdirSync, statSync, writeFileSync, existsSync} from 'node:fs';
import path from 'node:path';

const ROOT = path.resolve(new URL('..', import.meta.url).pathname);
const CSS_DIR = path.join(ROOT, 'public/s/css');
const SRC = path.join(ROOT, 'src/cljs');
const BASELINE = path.join(ROOT, 'tools/theme-baseline.json');

const css = readdirSync(CSS_DIR).filter(f => f.startsWith('bundle')).map(f => readFileSync(path.join(CSS_DIR, f), 'utf8')).join('\n');
const defined = new Set([...css.matchAll(/(--us-[a-z0-9-]+)\s*:/g)].map(m => m[1]));

const files = [];
(function walk(dir) {
  for (const f of readdirSync(dir)) {
    const p = path.join(dir, f);
    if (statSync(p).isDirectory()) walk(p);
    else if (/\.clj[sc]?$/.test(f)) files.push(p);
  }
})(SRC);

const LITERAL = /#[0-9a-fA-F]{3,8}\b|\b(?:rgba?|hsla?|oklch|oklab)\(|"(?:white|black)"|:(?:white|black)\b(?=[\s})\]])/g;
// The line without its ; comment (a ; inside a string is CSS, not a comment).
const stripComment = line => {
  let inString = false;
  for (let i = 0; i < line.length; i++) {
    const c = line[i];
    if (c === '\\') i++;
    else if (c === '"') inString = !inString;
    else if (c === ';' && !inString) return line.slice(0, i);
  }
  return line;
};
const errors = [];
const counts = {};
for (const file of files) {
  const rel = path.relative(ROOT, file);
  const lines = readFileSync(file, 'utf8').split('\n');
  let n = 0;
  lines.forEach((line, i) => {
    for (const m of line.matchAll(/var\((--us-[a-z0-9-]+)\s*[,)]/g))
      if (!defined.has(m[1])) errors.push(`${rel}:${i + 1}: ${m[1]} is not a theme token`);
    const code = stripComment(line);
    if (!code.trim() || code.includes('(css ')) return;
    // Color keys (:white, :black) are palette names, not CSS: only count them as values of a style key.
    const hits = [...code.matchAll(LITERAL)].filter(m => !m[0].startsWith(':') || /:(?:color|background|background-color|fill|stroke|border-color)\s+:(?:white|black)/.test(code));
    n += hits.length;
  });
  if (n) counts[rel] = n;
}

const update = process.argv.includes('--update');
const baseline = existsSync(BASELINE) ? JSON.parse(readFileSync(BASELINE, 'utf8')) : {};
for (const [rel, n] of Object.entries(counts))
  if (n > (baseline[rel] ?? 0) && !update)
    errors.push(`${rel}: ${n} literal colors (baseline ${baseline[rel] ?? 0}); use a theme token (var(--us-…)) instead`);
if (update) {
  const next = {};
  for (const rel of Object.keys(counts).sort()) next[rel] = Math.min(counts[rel], baseline[rel] ?? counts[rel]);
  writeFileSync(BASELINE, JSON.stringify(next, null, 1) + '\n');
}
if (errors.length) {
  console.error(errors.join('\n'));
  process.exit(1);
}
console.log('theme ok');
