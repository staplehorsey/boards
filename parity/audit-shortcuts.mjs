#!/usr/bin/env node
// Audits the port's keyboard modes against the original's.
//   node parity/audit-shortcuts.mjs
//
// How the original binds shortcuts (main.js): there is no registry-to-key
// mechanism. Every key is listed in a keyboard mode (xV, one method per
// :kb-mode/* keyword), and C8d binds the active modes' lists. A command spec
// (DV/CV) that carries an :eM key shares the map with a mode list only where
// the mode lists it, so a spec's shortcut alone binds nothing (the template
// tool's defmod-alt-T, the pan tool's space and the text size keys are display
// only). The port keeps the same shape: board/keyboard.cljs lists the modes.
//
// This script extracts, per mode, the key strings of the original's xV
// methods and checks that the port's mode (the strings in its
// keyboard/mode-shortcuts method, or in a helper of board/keyboard.cljs)
// lists each, so a mode's key cannot silently go missing. Keys compare as
// chords ("shift-defmod-g" = "defmod-shift-g"). Keys generated from tool
// tables (flowchart shapes, wireframe components) are not literals in either
// source; the 18-keyboard-tools scenario covers them. KNOWN_GAPS lists the
// original's keys not ported yet, with the reason; a gap that gets ported must
// come off the list (the script fails until it does).
import path from 'node:path';
import {readFile} from 'node:fs/promises';
import {ROOT} from './lib/harness.mjs';

const MODS = {option: 'alt', super: 'meta', win: 'meta', control: 'ctrl', cmd: 'meta', defmod: 'mod'};
export function chord(s) {
  const parts = s.replace(/\\x3d/g, '=').toLowerCase().split(/-(?!$)/);
  const key = parts.pop();
  return [...new Set(parts.map(m => MODS[m] || m))].sort().concat(key).join('+');
}

// Keys the port builds from tool tables (board.wireframe.element.model/elements).
const GENERATED = {'kb-mode/wireframe-tool': ['d', 'l', 'r', 'o', 'b', 'p', 'a', 'g', 'v']};

const KNOWN_GAPS = {
  // The notes feature has no note objects in the port: the note mode (Expand card,
  // Add card, Edit stack title) and its tool mode go with them. The local
  // reference cannot reach it either: the mode needs the :notes-in-boards plan
  // feature, which the local workspace lacks (its toolbar lists Diagram, Wireframe
  // and Card mode only), so there is nothing to compare a port with.
  'kb-mode/note': {'*': 'note objects (notes feature)'},
  'kb-mode/notes-tool': {'*': 'note objects (notes feature)'},
  'kb-mode/sequence-diagram': {'*': 'sequence diagrams'},
  // Defined (Close popup on esc) but never entered anywhere in the original.
  'kb-mode/popup': {'*': 'never entered by the original'},
};

const main = (await readFile(path.join(ROOT, 'src/recovered/main.js'), 'utf8')).split('\n');
const names = {};
for (const l of main) {
  const m = l.match(/^\s*(?:var )?([\w$]+) = new \$W\.A\("kb-mode", "([^"]+)"/);
  if (m) names[m[1]] = `kb-mode/${m[2]}`;
}
const starts = main.flatMap((l, i) => {
  const m = l.match(/^\s*xV\.J\(null, ([\w$.]+)/);
  return m && names[m[1]] ? [[i, names[m[1]]]] : [];
});
const original = {};
for (const [i, mode] of starts) {
  // A method ends at the next top-level statement that is not part of its list.
  let end = i + 1;
  while (end < main.length && !/^  (xV\.J|[A-Za-z$_]+\.J|var |[A-Za-z$_]+ = )/.test(main[end])) end++;
  const keys = [...main.slice(i, end).join('\n').matchAll(/\$W\.eM, "([^"]+)"/g)].map(m => m[1]);
  original[mode] = [...(original[mode] || []), ...keys];
}

// Lists a mode takes from helper functions (the board mode spreads the clipboard keys ASg and
// the zoom keys uTg in): their keys count as the mode's, and the port's helpers in
// board/keyboard.cljs (clipboard-shortcuts, zoom-shortcuts) as its.
const HELPERS = {'kb-mode/board': ['ASg', 'uTg']};
for (const [mode, fns] of Object.entries(HELPERS)) {
  for (const fn of fns) {
    const i = main.findIndex(l => l.startsWith(`  ${fn} = function`));
    if (i < 0) throw new Error(`helper ${fn} not found`);
    let end = i + 1;
    while (end < main.length && !/^  [A-Za-z$_][\w$]* = /.test(main[end])) end++;
    const keys = [...main.slice(i, end).join('\n').matchAll(/\$W\.eM, "([^"]+)"/g)].map(m => m[1]);
    original[mode] = [...(original[mode] || []), ...keys];
  }
}

const port = {};
const files = ['src/cljs/board/keyboard.cljs', 'src/cljs/board/toolbar/views.cljs'];
const sources = await Promise.all(files.map(f => readFile(path.join(ROOT, f), 'utf8')));
for (const src of sources) {
  for (const m of src.matchAll(/defmethod keyboard\/mode-shortcuts (:kb-mode\/[\w-]+)[\s\S]*?(?=\n\((?:def|ns)|$)/g)) {
    const mode = m[1].slice(1);
    port[mode] = [...(port[mode] || []), ...[...m[0].matchAll(/"([^"\s]+)"/g)].map(k => k[1])];
  }
}
// Keys a mode takes from a helper of board/keyboard.cljs count too.
const helperKeys = new Set([...sources[0].matchAll(/"([^"\s]+)"/g)].map(k => chord(k[1])));

let failed = false;
for (const [mode, keys] of Object.entries(original).sort()) {
  const gaps = KNOWN_GAPS[mode] || {};
  if (gaps['*']) continue;
  const have = new Set([...(port[mode] || []), ...(HELPERS[mode] ? helperKeys : [])].map(chord));
  const missing = [...new Set(keys)].filter(k => !have.has(chord(k)) && !(k in gaps) && !(GENERATED[mode] || []).includes(k));
  if (missing.length) {
    failed = true;
    console.log(`${mode}: not bound by the port: ${missing.join('  ')}`);
  }
  for (const k of Object.keys(gaps)) {
    if (have.has(chord(k))) {
      failed = true;
      console.log(`${mode}: ${k} is ported; remove it from KNOWN_GAPS`);
    }
  }
}
console.log(failed ? 'FAIL' : `ok: ${Object.keys(original).length} original modes audited`);
process.exit(failed ? 1 : 0);
