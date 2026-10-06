#!/usr/bin/env node
// Runs the port-only scenarios (parity/port-only/): behaviour the reference
// build can't show locally, so there is nothing to score against. Each runs
// against the reimplementation alone and passes when it finishes without a
// failure or a page error; scenarios check what they expect themselves
// (throw, or use node:assert). Screenshots of each checkpoint go to
// parity/out-port-only/<scenario>/.
//
//   node parity/port-only.mjs [--only name]
import {readdir, mkdir, writeFile, rm, access} from 'node:fs/promises';
import {execSync} from 'node:child_process';
import path from 'node:path';
import {ROOT, startTargets, launchBrowser, runScenario} from './lib/harness.mjs';

const args = process.argv.slice(2);
const option = name => { const i = args.indexOf('--' + name); return i >= 0 ? args[i + 1] : null; };
const only = option('only');
const OUT = path.join(ROOT, 'parity/out-port-only');

if (!(await access(path.join(ROOT, 'target/next/js/main.js')).then(() => true, () => false)))
  execSync('npx shadow-cljs compile app', {cwd: ROOT, stdio: 'inherit'});

const dir = path.join(ROOT, 'parity/port-only');
const scenarios = [];
for (const file of (await readdir(dir)).filter(f => f.endsWith('.mjs')).sort()) {
  const scenario = (await import(path.join(dir, file))).default;
  scenario.name ??= file.replace(/\.mjs$/, '');
  if (!only || scenario.name.includes(only)) scenarios.push(scenario);
}

await rm(OUT, {recursive: true, force: true});
const servers = await startTargets(['next']);
const browser = await launchBrowser();
let failed = 0;
for (const scenario of scenarios) {
  const run = await runScenario({browser, target: 'next', baseUrl: servers.next.url, scenario,
                                 fixtures: path.join(ROOT, 'parity/fixtures')});
  const out = path.join(OUT, scenario.name);
  await mkdir(out, {recursive: true});
  for (const c of run.checkpoints) if (c.png) await writeFile(path.join(out, `${c.name}.png`), c.png);
  const errors = [...(run.errors || []), ...run.checkpoints.flatMap(c => c.errors || [])];
  const ok = !run.failure && errors.length === 0;
  if (!ok) failed++;
  console.log(`${ok ? 'ok  ' : 'FAIL'} ${scenario.name} (${run.checkpoints.length} checkpoints)` +
              (run.failure ? `: ${run.failure}` : '') + (errors.length ? ` page errors: ${errors.join(' | ')}` : ''));
}
await browser.close();
for (const s of Object.values(servers)) s.close?.();
console.log(failed ? `${failed} of ${scenarios.length} failed` : `all ${scenarios.length} passed`);
process.exit(failed ? 1 : 0);
