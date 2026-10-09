#!/usr/bin/env node
// Doc-channel audit: plays the scenarios that observe the persisted document against both builds
// (without pictures or DOM, so it is quick) and writes, per checkpoint, the normalized reference and
// port documents to parity/out-doc/<scenario>/<checkpoint>.{reference,next}.json. The audit
// (docs/SEMANTIC-AUDIT.md) groups their key-level differences with parity/doc-audit-report.mjs.
//
//   node parity/doc-audit.mjs [--part i/n] [--only text]
import {readdir, readFile, mkdir, writeFile} from 'node:fs/promises';
import path from 'node:path';
process.env.PARITY_DOC_ONLY = '1';
const {ROOT, startTargets, launchBrowser, runScenario} = await import('./lib/harness.mjs');
const {normalizeDocument} = await import('./lib/compare.mjs');

const args = process.argv.slice(2);
const option = name => { const i = args.indexOf('--' + name); return i >= 0 ? args[i + 1] : null; };
const only = option('only');
const [part, parts] = (option('part') || '0/1').split('/').map(Number);
const OUT = path.join(ROOT, 'parity/out-doc');
const dir = path.join(ROOT, 'parity/scenarios');
let scenarios = [];
for (const file of (await readdir(dir)).filter(f => f.endsWith('.mjs')).sort()) {
  // Scenarios that opt out of the document channel have nothing to audit.
  if ((await readFile(path.join(dir, file), 'utf8')).includes('doc: false')) continue;
  const scenario = (await import(path.join(dir, file))).default;
  scenario.name ??= file.replace(/\.mjs$/, '');
  if (!only || scenario.name.includes(only)) scenarios.push(scenario);
}
// In a fixed scattered order, so a run that is stopped early has seen every kind of scenario.
const order = name => [...name].reduce((h, c) => (h * 31 + c.charCodeAt(0)) >>> 0, 7);
scenarios = scenarios.sort((a, b) => order(a.name) - order(b.name)).filter((_, i) => i % parts === part);
const servers = await startTargets(['reference', 'next']);
const browser = await launchBrowser();
for (const scenario of scenarios) {
  const runs = {};
  for (const target of ['reference', 'next']) runs[target] = await runScenario({browser, target, baseUrl: servers[target].url, scenario, fixtures: path.join(ROOT, 'parity/fixtures')});
  const out = path.join(OUT, scenario.name);
  await mkdir(out, {recursive: true});
  for (const point of runs.reference.checkpoints) {
    const other = runs.next.checkpoints.find(c => c.name === point.name);
    if (point.doc === undefined || point.doc === null) continue;
    await writeFile(path.join(out, `${point.name}.reference.json`), normalizeDocument(point.doc) ?? '');
    await writeFile(path.join(out, `${point.name}.next.json`), normalizeDocument(other?.doc) ?? '');
  }
  console.log(scenario.name, runs.reference.failure ? 'REF-FAIL' : '', runs.next.failure ? 'NEXT-FAIL' : '');
}
await browser.close();
for (const s of Object.values(servers)) s.close();
