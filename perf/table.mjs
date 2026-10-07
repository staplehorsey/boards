// A Markdown table of runs.jsonl: for each scenario (editors, viewers, mode)
// and server (label prefix), the median over the repeats of each number.
//
//   node perf/table.mjs <since ISO time> <prefix> [<prefix> …]
import {readFileSync} from 'node:fs';

const [since, ...prefixes] = process.argv.slice(2);
const rows = readFileSync(new URL('./results/runs.jsonl', import.meta.url), 'utf8').trim().split('\n').map(l => JSON.parse(l))
  .filter(r => r.at >= since && prefixes.some(p => r.label.startsWith(`${p}-`)));
const med = xs => { const s = xs.filter(x => x != null && !Number.isNaN(x)).sort((a, b) => a - b); return s.length ? s[Math.floor((s.length - 1) / 2)] : null; };
// Times in ms (seconds past 1,000), counts as they are.
const fmt = x => x == null ? '–' : x >= 1000 ? `${(x / 1000).toFixed(1)} s` : `${Math.round(x)} ms`;
const num = x => x == null ? '–' : `${Math.round(x)}`;
const groups = new Map();
for (const r of rows) {
  const server = prefixes.find(p => r.label.startsWith(`${p}-`));
  const key = `${r.opt.editors}|${r.opt.viewers}|${r.opt.mode}|${server}`;
  if (!groups.has(key)) groups.set(key, []);
  groups.get(key).push(r);
}
const lat = (rs, k, q) => med(rs.map(r => r.latency[k]?.[q]));
console.log('| editors | viewers | viewers come in as | server | runs | connect: setup p50 / p95 | writes/s | items → editors p50 / p99 | items → viewers p50 / p99 | presence → viewers p50 / p99 | server CPU (100 = a core) | server RSS MB | DB transactions/s | diverged at the end (after 60 s) | machine load |');
console.log('|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|');
const keys = [...groups.keys()].sort((a, b) => {
  const [ea, va, ma, sa] = a.split('|'), [eb, vb, mb, sb] = b.split('|');
  return ma.localeCompare(mb) || +va - +vb || +ea - +eb || prefixes.indexOf(sa) - prefixes.indexOf(sb);
});
for (const key of keys) {
  const rs = groups.get(key);
  const [e, v, mode, server] = key.split('|');
  const div = rs.map(r => `${r.correctness.diverged}/${r.correctness.tracked} (${r.correctness.divergedAfter ?? '?'})`).join(', ');
  console.log(`| ${e} | ${v} | ${mode === 'link' ? 'link guests' : 'members'} | ${server} | ${rs.length} | ${fmt(med(rs.map(r => r.connect.totalMs.p50)))} / ${fmt(med(rs.map(r => r.connect.totalMs.p95)))}`
    + ` | ${num(med(rs.map(r => r.run.writesPerSec)))} | ${fmt(lat(rs, 'itemsToEditor', 'p50'))} / ${fmt(lat(rs, 'itemsToEditor', 'p99'))}`
    + ` | ${fmt(lat(rs, 'itemsToViewer', 'p50'))} / ${fmt(lat(rs, 'itemsToViewer', 'p99'))} | ${fmt(lat(rs, 'presenceToViewer', 'p50'))} / ${fmt(lat(rs, 'presenceToViewer', 'p99'))}`
    + ` | ${num(med(rs.map(r => r.server.cpuPct)))} | ${num(med(rs.map(r => r.server.rssMaxMB)))} | ${num(med(rs.map(r => r.db?.commitsPerSec)))} | ${div} | ${rs.map(r => r.machine.loadAvg[0].toFixed(0)).join(', ')} |`);
}
