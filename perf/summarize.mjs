// One line per run in perf/results/runs.jsonl (or the files given): the key numbers.
import {readFileSync} from 'node:fs';
const file = process.argv[2] || new URL('./results/runs.jsonl', import.meta.url).pathname;
const filter = process.argv[3] ? new RegExp(process.argv[3]) : null;
const rows = readFileSync(file, 'utf8').trim().split('\n').map(l => JSON.parse(l)).filter(r => !filter || filter.test(r.label));
const f = h => h ? `${h.p50}/${h.p95}/${h.p99}` : '-';
console.log(['label', 'git', 'E', 'V', 'mode', 'obj', 'conn ok', 'setup p50/p95 ms', 'w/s', 'items→ed p50/95/99', 'items→viewer', 'presence→viewer', 'ack', 'srv cpu%', 'rss MB', 'db commits/s', 'resyncs', 'closes', 'diverged', 'load', 'loadgen cpu%/loop p99ms'].join(' | '));
for (const r of rows) {
  console.log([r.label, r.git, r.opt.editors, r.opt.viewers, r.opt.mode, r.opt.objects, `${r.connect.connected}/${r.connect.clients}`,
    `${r.connect.totalMs.p50}/${r.connect.totalMs.p95}`, r.run.writesPerSec, f(r.latency.itemsToEditor), f(r.latency.itemsToViewer), f(r.latency.presenceToViewer), f(r.latency.ack),
    r.server.cpuPct, r.server.rssMaxMB, r.db?.commitsPerSec, r.run.resyncs, r.run.closes, `${r.correctness.diverged}/${r.correctness.tracked}${r.correctness.divergedAfter != null ? ` (${r.correctness.divergedAfter} after ${r.correctness.convergedAfterSecs ?? '60+'}s)` : ''}`, r.machine.loadAvg[0].toFixed(1), (r.loadgen.workers || []).map(w => `${w.cpuPct}/${w.loopDelayP99}`).join(' ')].join(' | '));
}
