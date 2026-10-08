#!/usr/bin/env node
// Groups the key-level differences of the documents parity/doc-audit.mjs wrote (parity/out-doc):
// per object type, the data keys only the reference stores, the ones only the port stores, and
// the keys both store with a different kind of value (number against string, integer against
// fraction, keyword against string) or a different value. Prints a table; the audit reads it.
//
//   node parity/doc-audit-report.mjs [--samples 3]
import {readdir, readFile} from 'node:fs/promises';
import path from 'node:path';
import {ROOT} from './lib/harness.mjs';

const OUT = path.join(ROOT, 'parity/out-doc');
const samples = Number(process.argv[process.argv.indexOf('--samples') + 1]) || 3;

const parseBody = text => {
  const i = text.indexOf('\n{\n "items"');
  try { return JSON.parse(text.slice(i + 1)); } catch { return null; }
};
const unq = k => k.replace(/^"|"$/g, '').replace(/^\\"|\\"$/g, '').replace(/<id\d+>/g, '<id>');
const kind = v => v === null ? 'null' : Array.isArray(v) ? 'array' : typeof v === 'number' ? (Number.isInteger(v) ? 'int' : 'float')
  : typeof v === 'string' ? (v.startsWith(':') ? 'keyword' : /^<id\d+>$/.test(v) ? 'id' : 'string') : typeof v;
// path -> [kind, value]; arrays by position are collapsed to [] (their elements are listed once).
function flatten(v, p, out, depth = 0) {
  // The per-character nodes of a doc are keyed by site-made ids: lane H's, not compared here.
  if (p.includes('.:nodes.') || p.endsWith('.:nodes')) return;
  if (v && typeof v === 'object' && !Array.isArray(v)) {
    for (const [k, x] of Object.entries(v)) flatten(x, p + '.' + unq(k), out, depth + 1);
  } else if (Array.isArray(v)) {
    out.set(p + '[]', ['array', v.length]);
    if (depth < 6) v.slice(0, 4).forEach(x => flatten(x, p + '[]', out, depth + 1));
  } else out.set(p, [kind(v), v]);
}
const get = (m, k) => m?.[k] ?? m?.[`"${k}"`] ?? m?.[`\\"${k}\\"`];
const typeOf = item => { const d = get(item, ':data'); return (unq(String(get(item, ':item-type') ?? '?')) + '/' + (get(d, ':object-type') ?? get(d, ':item-type') ?? '')).replace(/"/g, ''); };

const stats = new Map(); // type -> path -> {ref, next, kindDiff, valueDiff, samples}
const bump = (type, p) => {
  if (!stats.has(type)) stats.set(type, new Map());
  const m = stats.get(type);
  if (!m.has(p)) m.set(p, {ref: 0, next: 0, both: 0, kind: new Map(), values: 0, scenarios: new Set(), samples: []});
  return m.get(p);
};
let pairs = 0;
for (const scenario of await readdir(OUT)) {
  for (const file of (await readdir(path.join(OUT, scenario))).filter(f => f.endsWith('.reference.json'))) {
    const name = file.replace('.reference.json', '');
    const a = parseBody(await readFile(path.join(OUT, scenario, file), 'utf8'));
    const b = parseBody(await readFile(path.join(OUT, scenario, name + '.next.json'), 'utf8').catch(() => ''));
    if (!a || !b) continue;
    pairs++;
    const group = items => { const g = new Map(); for (const it of items) { const t = typeOf(it); (g.get(t) ?? g.set(t, []).get(t)).push(it); } return g; };
    const ga = group(a.items), gb = group(b.items);
    for (const [type, xs] of ga) {
      const ys = gb.get(type) ?? [];
      xs.forEach((x, i) => {
        const fa = new Map(), fb = new Map();
        flatten(get(x, ':data'), '', fa);
        const y = ys[i];
        if (y) flatten(get(y, ':data'), '', fb);
        for (const [p, [ka, va]] of fa) {
          const s = bump(type, p); s.scenarios.add(scenario);
          if (!y) continue;
          if (!fb.has(p)) { s.ref++; if (s.samples.length < samples) s.samples.push(`${scenario}:${name} ref-only ${JSON.stringify(va)?.slice(0, 60)}`); continue; }
          s.both++;
          const [kb, vb] = fb.get(p);
          if (ka !== kb) { s.kind.set(`${ka}->${kb}`, (s.kind.get(`${ka}->${kb}`) ?? 0) + 1); if (s.samples.length < samples) s.samples.push(`${scenario}:${name} ${JSON.stringify(va)?.slice(0, 40)} vs ${JSON.stringify(vb)?.slice(0, 40)}`); }
          else if (ka !== 'array' && JSON.stringify(va) !== JSON.stringify(vb)) { s.values++; if (s.samples.length < samples) s.samples.push(`${scenario}:${name} ${JSON.stringify(va)?.slice(0, 40)} vs ${JSON.stringify(vb)?.slice(0, 40)}`); }
        }
        for (const [p, [, vb]] of fb) if (!fa.has(p)) { const s = bump(type, p); s.next++; s.scenarios.add(scenario); if (s.samples.length < samples) s.samples.push(`${scenario}:${name} next-only ${JSON.stringify(vb)?.slice(0, 60)}`); }
      });
    }
  }
}
console.log(`${pairs} checkpoints compared\n`);
for (const [type, m] of [...stats].sort()) {
  const rows = [...m].filter(([, s]) => s.ref || s.next || s.kind.size || s.values).sort((x, y) => (y[1].ref + y[1].next + y[1].values) - (x[1].ref + x[1].next + x[1].values));
  if (!rows.length) continue;
  console.log(`## ${type}`);
  for (const [p, s] of rows.slice(0, 40)) {
    console.log(`  ${p}: ref-only ${s.ref}, port-only ${s.next}, both ${s.both}` + (s.kind.size ? `, kinds ${[...s.kind].map(([k, n]) => k + '×' + n).join(' ')}` : '') + (s.values ? `, values differ ${s.values}` : '') + `  [${s.scenarios.size} scenarios]`);
    for (const x of s.samples) console.log('      ' + x);
  }
}
