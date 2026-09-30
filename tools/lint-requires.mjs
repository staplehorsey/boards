#!/usr/bin/env node
// Every subscription or event referenced by a namespaced keyword must come from a
// namespace the file requires; otherwise it may not be loaded (and registered)
// when used. Reports keyword namespaces that are ported (exist under src/cljs)
// or missing entirely.  node tools/lint-requires.mjs
import {readdir, readFile} from 'node:fs/promises';
import path from 'node:path';

const ROOT = path.resolve(new URL('..', import.meta.url).pathname, 'src/cljs');
async function* walk(dir) {
  for (const e of await readdir(dir, {withFileTypes: true})) {
    const p = path.join(dir, e.name);
    if (e.isDirectory()) yield* walk(p); else if (p.endsWith('.cljs')) yield p;
  }
}
const files = new Map();
for await (const file of walk(ROOT)) {
  const text = await readFile(file, 'utf8');
  const ns = text.match(/^\(ns ([\w.?!-]+)/m)?.[1];
  files.set(ns, {file, text});
}
// Keyword namespaces that are data, not code (plain map keys and library keywords).
const DATA = /^(uni\.flow|cljs\.|goog\.)|\.routes$/; // route names are data
let problems = 0;
for (const [ns, {file, text}] of files) {
  const head = text.slice(0, text.indexOf(')\n\n') + 1);
  const required = new Set([...head.matchAll(/\[([\w.?!-]+)(?=[\s\]])/g)].map(m => m[1]));
  const code = text.slice(head.length).replace(/"(?:[^"\\]|\\.)*"/g, '').replace(/;.*$/gm, '');
  const refs = new Set([...code.matchAll(/(?<![\w:])::?([a-z][\w-]*(?:\.[\w-]+)+)\/[\w?!<>*+'-]+/g)]
    .filter(m => !m[0].startsWith('::')).map(m => m[1]));
  for (const ref of refs) {
    if (ref === ns || required.has(ref) || DATA.test(ref)) continue;
    problems++;
    console.log(`${path.relative(ROOT, file)}: uses :${ref}/… without requiring ${ref}${files.has(ref) ? '' : ' (not ported yet)'}`);
  }
}
if (problems) process.exitCode = 1; else console.log('requires ok');
