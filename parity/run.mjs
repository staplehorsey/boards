#!/usr/bin/env node
// Differential parity runner: plays every scenario against the reference build
// (the recovered original, dist/) and the reimplementation (target/next), then
// scores how closely the reimplementation matches on each channel.
//
//   node parity/run.mjs                   all scenarios, both targets
//   node parity/run.mjs --only sticky     scenarios whose name contains "sticky"
//   node parity/run.mjs --targets reference   check scenarios against the reference only
//   node parity/run.mjs --record          append the result to parity/history.ndjson
import {readdir, mkdir, writeFile, rm, appendFile, access} from 'node:fs/promises';
import {execSync} from 'node:child_process';
import path from 'node:path';
import {ROOT, startTargets, launchBrowser, runScenario} from './lib/harness.mjs';
import {decode, encode, diff} from './lib/png.mjs';
import {normalizeDocument, normalizeDom, sequenceSimilarity, firstDifferences, significantEvents} from './lib/compare.mjs';

const args = process.argv.slice(2);
const option = name => { const i = args.indexOf('--' + name); return i >= 0 ? args[i + 1] : null; };
const only = option('only');
const targets = (option('targets') || 'reference,next').split(',');
const OUT = path.join(ROOT, 'parity/out');

const exists = file => access(file).then(() => true, () => false);
if (targets.includes('reference') && !(await exists(path.join(ROOT, 'dist/index.html')))) execSync('npm run build:reference', {cwd: ROOT, stdio: 'inherit'});
if (targets.includes('next') && !process.env.PARITY_SELF && !(await exists(path.join(ROOT, 'target/next/js/main.js')))) execSync('npx shadow-cljs compile app', {cwd: ROOT, stdio: 'inherit'});

const scenarioDir = path.join(ROOT, 'parity/scenarios');
const scenarios = [];
for (const file of (await readdir(scenarioDir)).filter(f => f.endsWith('.mjs')).sort()) {
  const scenario = (await import(path.join(scenarioDir, file))).default;
  scenario.name ??= file.replace(/\.mjs$/, '');
  if (!only || scenario.name.includes(only)) scenarios.push(scenario);
}

await rm(OUT, {recursive: true, force: true});
const servers = await startTargets(targets);
const browser = await launchBrowser();
const fixtures = path.join(ROOT, 'parity/fixtures');
const mean = xs => (xs.length ? xs.reduce((a, b) => a + b, 0) / xs.length : 0);
const results = [];

for (const scenario of scenarios) {
  const runs = Object.fromEntries(await Promise.all(targets.map(async target =>
    [target, await runScenario({browser, target, baseUrl: servers[target].url, scenario, fixtures})])));
  const dir = path.join(OUT, scenario.name);
  await mkdir(dir, {recursive: true});
  const ref = runs.reference, next = runs.next;
  const result = {name: scenario.name, failure: {}, checkpoints: []};
  for (const [target, run] of Object.entries(runs)) if (run.failure) result.failure[target] = run.failure;

  for (const refPoint of ref?.checkpoints ?? []) {
    const nextPoint = next?.checkpoints.find(c => c.name === refPoint.name);
    const scores = {}, notes = {};
    if (refPoint.errors.length) notes.referenceErrors = refPoint.errors;
    if (nextPoint?.errors.length) notes.nextErrors = nextPoint.errors;
    if (refPoint.png) await writeFile(path.join(dir, `${refPoint.name}.reference.png`), refPoint.png);
    if (next) {
      if (refPoint.dom) {
        const a = normalizeDom(refPoint.dom), b = normalizeDom(nextPoint?.dom ?? []);
        scores.dom = sequenceSimilarity(a, b);
        if (scores.dom < 1) await writeFile(path.join(dir, `${refPoint.name}.dom.diff`), firstDifferences(a, b, 5000).join('\n'));
      }
      if (refPoint.doc !== undefined) {
        const a = normalizeDocument(refPoint.doc), b = normalizeDocument(nextPoint?.doc);
        scores.doc = a === b ? 1 : sequenceSimilarity((a ?? '').split('\n'), (b ?? '').split('\n'));
        if (scores.doc < 1) await writeFile(path.join(dir, `${refPoint.name}.doc.diff`), firstDifferences((a ?? '').split('\n'), (b ?? '').split('\n'), 200).join('\n'));
      }
      const ea = significantEvents(refPoint.events), eb = significantEvents(nextPoint?.events ?? []);
      scores.events = sequenceSimilarity(ea, eb);
      if (scores.events < 1) notes.events = {reference: ea, next: eb};
      if (refPoint.png) {
        if (nextPoint?.png) {
          await writeFile(path.join(dir, `${refPoint.name}.next.png`), nextPoint.png);
          const d = diff(decode(refPoint.png), decode(nextPoint.png));
          scores.pixels = d.score;
          if (d.score < 1) await writeFile(path.join(dir, `${refPoint.name}.diff.png`), encode(d.image));
        } else scores.pixels = 0;
      }
    }
    result.checkpoints.push({name: refPoint.name, score: mean(Object.values(scores)), scores, notes});
  }
  result.score = ref?.failure ? null : mean(result.checkpoints.map(c => c.score));
  results.push(result);
}

await browser.close();
for (const s of Object.values(servers)) s.close();

const scored = results.filter(r => r.score !== null);
const total = mean(scored.map(r => r.score));
const report = {date: new Date().toISOString(), targets, total, scenarios: results};
await mkdir(OUT, {recursive: true});
await writeFile(path.join(OUT, 'report.json'), JSON.stringify(report, null, 1));

const pct = x => (x == null ? '   — ' : (100 * x).toFixed(1).padStart(5) + '%');
console.log('\nscenario                               score   dom    doc    events pixels');
for (const r of results) {
  if (r.failure.reference) console.log(`${r.name.padEnd(36)} REFERENCE FAILED: ${r.failure.reference}`);
  for (const c of r.checkpoints) {
    const s = c.scores;
    console.log(`${(r.name + ':' + c.name).slice(0, 36).padEnd(36)} ${pct(c.score)} ${pct(s.dom)} ${pct(s.doc)} ${pct(s.events)} ${pct(s.pixels)}`);
  }
  if (r.failure.next) console.log(`${''.padEnd(36)} next failed: ${r.failure.next}`);
}
if (targets.includes('next')) console.log(`\nTOTAL PARITY ${pct(total)} across ${scored.length} scenarios (details: parity/out/)`);

if (args.includes('--record') && targets.includes('next')) {
  const commit = execSync('git rev-parse --short HEAD', {cwd: ROOT}).toString().trim();
  await appendFile(path.join(ROOT, 'parity/history.ndjson'), JSON.stringify({date: report.date, commit, platform: process.platform, total, scenarios: Object.fromEntries(scored.map(r => [r.name, +r.score.toFixed(4)]))}) + '\n');
}
