#!/usr/bin/env node
// Explains class differences in a parity DOM diff: pairs each changed line
// (- reference / + next) and shows the declarations that differ.
//   node tools/dom-classes.mjs parity/out/02-boot-fixture/boot.dom.diff
import {readFile} from 'node:fs/promises';
import {cssTable, describeClasses} from './css-table.mjs';

const table = await cssTable();
const lines = (await readFile(process.argv[2], 'utf8')).split('\n');
const classesOf = l => (l.match(/class="([^"]*)"/)?.[1] ?? '').split(' ').filter(Boolean);
const shape = l => l.replace(/class="[^"]*"/, '').replace(/data-tooltip-id="[^"]*"/, '').trim().slice(2).trim();
// Pair lines within each hunk: a run of '-' lines then a run of '+' lines, by tag in order.
const hunks = [];
let cur = null;
for (const l of lines) {
  if (l.startsWith('- ')) { if (!cur || cur.add.length) hunks.push(cur = {del: [], add: []}); cur.del.push(l); }
  else if (l.startsWith('+ ')) { if (!cur) hunks.push(cur = {del: [], add: []}); cur.add.push(l); }
  else cur = null;
}
const tagOf = l => shape(l).split(' ')[0];
for (const {del, add} of hunks) {
  const pool = [...del];
  for (const a of add) {
    const i = pool.findIndex(r => tagOf(r) === tagOf(a));
    const ref = i >= 0 ? pool.splice(i, 1)[0] : null;
    const [x, y] = [classesOf(ref ?? ''), classesOf(a)];
    const onlyRef = x.filter(c => !y.includes(c)), onlyNext = y.filter(c => !x.includes(c));
    if (ref && !onlyRef.length && !onlyNext.length && shape(ref) === shape(a)) continue;
    console.log(a.slice(0, 150));
    if (!ref) { console.log('   (no reference counterpart)'); continue; }
    if (shape(ref) !== shape(a)) console.log('   attrs ref: ', shape(ref).replace(/^\S+/, '').slice(0, 200));
    if (onlyRef.length) console.log('   reference:', onlyRef.join(' '), describeClasses(table, onlyRef.join(' ')));
    if (onlyNext.length) console.log('   next:     ', onlyNext.join(' '), describeClasses(table, onlyNext.join(' ')));
  }
  for (const r of pool) console.log(r.slice(0, 150), '\n   (missing in next)');
}
