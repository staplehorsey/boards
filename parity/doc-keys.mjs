#!/usr/bin/env node
// Doc editing parity: plays the cases of parity/lib/doc-cases.mjs (keys typed in a new doc) on a build
// and compares, after every key, the doc's blocks and selection with the recorded ones (the reference
// build's). With --record, each case is printed as a JSON line with what the target showed instead,
// to record the cases from the reference (`--target reference --record`).
//
//   node parity/doc-keys.mjs [--target reference|next] [--only name] [--shard i/n] [--record]
import path from 'node:path';
import {strict as assert} from 'node:assert';
import {ROOT, startTargets, launchBrowser, runScenario} from './lib/harness.mjs';
import {CASES} from './lib/doc-cases.mjs';
import {playCase} from './lib/doc-editor.mjs';

const args = process.argv.slice(2);
const option = name => { const i = args.indexOf('--' + name); return i >= 0 ? args[i + 1] : null; };
const target = option('target') || 'next';
const only = option('only');
// --shard i/n: every n-th case from the i-th (from 1), to run the cases in several processes.
const [shard, shards] = (option('shard') || '1/1').split('/').map(Number);
const cases = CASES.filter(c => !only || c.name.includes(only)).filter((_, i) => i % shards === shard - 1);
const servers = await startTargets([target]);
const browser = await launchBrowser();
let failed = 0;
const run = await runScenario({browser, target, baseUrl: servers[target].url, fixtures: path.join(ROOT, 'parity/fixtures'),
  scenario: {fixture: 'basic', async run({page, settle}) {
    for (const c of cases) {
      if (args.includes('--record')) {
        await playCase(page, settle, c, {record: true});
        console.log(JSON.stringify(c));
        continue;
      }
      const diffs = await playCase(page, settle, c);
      if (diffs.length) failed++;
      console.log(`${diffs.length ? 'DIFF' : 'ok  '} ${c.name}`);
      for (const d of diffs) console.log('     ' + d);
    }
  }}});
await browser.close();
for (const s of Object.values(servers)) s.close();
if (run.failure) console.log('failure:', run.failure);
console.log(args.includes("--record") ? `${cases.length} cases recorded` : failed || run.failure ? `${failed} of ${cases.length} cases differ` : `all ${cases.length} cases match`);
process.exit(failed || run.failure ? 1 : 0);
