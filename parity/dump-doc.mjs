#!/usr/bin/env node
// Runs one scenario against one target and prints a checkpoint's board
// objects (their :data), for reading what the original stores.
//   node parity/dump-doc.mjs <scenario-prefix> <checkpoint> [reference|next]
import path from 'node:path';
import {readdir} from 'node:fs/promises';
import {startTargets, launchBrowser, runScenario, ROOT} from './lib/harness.mjs';
import {normalizeDocument} from './lib/compare.mjs';

const [prefix, cpName, target = 'reference'] = process.argv.slice(2);
const dir = path.join(ROOT, 'parity/scenarios');
const file = (await readdir(dir)).find(f => f.startsWith(prefix));
const scenario = (await import(path.join(dir, file))).default;
const servers = await startTargets([target]);
const browser = await launchBrowser();
const {checkpoints, failure} = await runScenario({browser, target, baseUrl: servers[target].url, scenario,
                                                  fixtures: path.join(ROOT, 'parity/fixtures')});
await browser.close();
if (failure) console.error('failure:', failure);
const cp = checkpoints.find(c => c.name === cpName) || checkpoints.at(-1);
console.log(normalizeDocument(cp.doc));
process.exit(0);
