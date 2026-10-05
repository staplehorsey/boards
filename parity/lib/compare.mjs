// Normalization and similarity scoring for parity observations. Every channel
// scores 0..1 so the harness can report a single hill-climbing number.
import transit from 'transit-js';

const UUID = /[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/gi;
const IS_UUID = /[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/i;

// Identifiers are random per run, so they are renamed in order of first appearance.
// The library's fixed ids (11111111-…, 22222222-…) are kept literally.
export function uuidNormalizer() {
  const seen = new Map();
  return text => text.replace(UUID, id => {
    const key = id.toLowerCase();
    if (/^(\d)\1{7}-/.test(key)) return key.slice(0, 8);
    if (!seen.has(key)) seen.set(key, `<id${seen.size + 1}>`);
    return seen.get(key);
  });
}

// ---- Persisted document -------------------------------------------------

function toPlain(value) {
  if (value == null || typeof value !== 'object') return value;
  if (transit.isKeyword(value)) return ':' + value.toString().replace(/^:/, '');
  if (transit.isUUID(value)) return value.toString();
  if (transit.isTaggedValue(value)) {
    if (value.tag === 'DateTime') return '<time>';
    return {['#' + value.tag]: toPlain(value.rep)};
  }
  if (Array.isArray(value)) return value.map(toPlain);
  if (transit.isMap(value) || value instanceof Map) {
    const entries = [];
    value.forEach((v, k) => entries.push([typeof k === 'string' ? k : JSON.stringify(toPlain(k)), toPlain(v)]));
    // Random ids as keys (a text's blocks) sort by what they hold instead,
    // so the numbering of ids doesn't depend on them.
    const key = ([k, v]) => (IS_UUID.test(k) ? '\uffff' + JSON.stringify(v).replace(UUID, '') : k);
    entries.sort((a, b) => (key(a) < key(b) ? -1 : key(a) > key(b) ? 1 : a[0] < b[0] ? -1 : a[0] > b[0] ? 1 : 0));
    return Object.fromEntries(entries);
  }
  if (transit.isSet(value)) return {'#set': [...value.values()].map(toPlain).map(v => JSON.stringify(v)).sort()};
  if (value instanceof Date) return '<time>';
  if (typeof value.toString === 'function' && value.constructor?.name === 'Long') return Number(value.toString());
  return value;
}

const reader = transit.reader('json', {
  mapBuilder: {init: () => new Map(), add: (m, k, v) => m.set(k, v), finalize: m => m},
  handlers: {DateTime: rep => '<time>', paper: rep => ({'#paper': rep})},
  defaultHandler: (tag, rep) => ({['#' + tag]: rep})
});

// Sort keys (:idx) made in a browser end with its random site id ("12/P3l=/";
// the original draws it from crypto.getRandomValues, which the harness can't
// seed), so the site id is masked.
const SITE_SUFFIX = /\/[^/]{1,8}\/$/;
function maskSiteIds(value) {
  if (Array.isArray(value)) return value.map(maskSiteIds);
  if (value && typeof value === 'object') {
    for (const [k, v] of Object.entries(value)) value[k] = k.replace(/"/g, '') === ':idx' && typeof v === 'string' ? v.replace(SITE_SUFFIX, '/<site>/') : maskSiteIds(v);
  }
  return value;
}

// Items are sorted by a content key so that insertion order differences do not
// matter, then identifiers are numbered in that stable order.
export function normalizeDocument(snapshot) {
  if (!snapshot) return null;
  const items = maskSiteIds(toPlain(reader.read(snapshot.data)));
  // Keys come out of toPlain quoted ("\":data\""), so look up both spellings.
  const get = (m, k) => m?.[k] ?? m?.[`"${k}"`];
  const sortKey = item => {
    const data = get(item, ':data');
    return JSON.stringify([get(item, ':item-type'), get(data, ':title') ?? get(data, ':name') ?? '', get(data, ':rect') ?? null, get(data, ':object-type') ?? null]).replace(UUID, '');
  };
  items.sort((a, b) => (sortKey(a) < sortKey(b) ? -1 : sortKey(a) > sortKey(b) ? 1 : 0));
  // Ids are numbered by item order first, so a differing `selected` does not shift them.
  const rename = uuidNormalizer();
  // Gensym counters in stored ids (mind map clip paths' mm-clip-G__716) differ
  // between builds, as in the DOM.
  const body = rename(JSON.stringify({items, userData: snapshot.userData ? toPlain(reader.read(snapshot.userData)) : null}, null, 1))
    .replace(/\bG__\d+/g, 'G__#');
  const head = rename(JSON.stringify({
    selected: snapshot.selected,
    preferences: snapshot.preferences ? toPlain(reader.read(snapshot.preferences)) : null
  }, null, 1));
  return head + '\n' + body;
}

// ---- DOM ----------------------------------------------------------------

// Serialized in the page (see harness.mjs) as indented lines; ids renamed here.
// Gensym counters (pane-134, navbar62, G__138, …symbol188) differ between
// builds, so a numeric suffix is masked. Atomic class hashes (us-095ad1d2) are kept.
const GENSYM = /([A-Za-z_]-?)(\d+)(?=$|[\s"#]|-<id|-[0-9a-f]{8}-|-content\b)/g;
const maskGensyms = line => line.replace(/[^\s"=]+/g, token =>
  /^(--)?us-[\w-]*[0-9a-f]{8}$/.test(token) ? token : token.replace(GENSYM, '$1#'));

// The icon sprite sheets (<svg data-total-symbols=…>) are appended to the body
// as their fetches finish, so the reference's order varies run to run; they
// are put in a fixed order (by size) where they stand.
const SPRITE = /^(\s*)svg aria-hidden="true" data-total-symbols="(\d+)"/;
function orderSprites(lines) {
  const indentOf = line => line.length - line.trimStart().length;
  const blocks = [];
  for (let i = 0; i < lines.length; i++) {
    const m = SPRITE.exec(lines[i]);
    if (!m) continue;
    let j = i + 1;
    while (j < lines.length && indentOf(lines[j]) > m[1].length) j++;
    blocks.push({start: i, end: j, size: Number(m[2]), indent: m[1].length});
    i = j - 1;
  }
  if (blocks.length < 2) return lines;
  const sorted = [...blocks].sort((a, b) => a.indent - b.indent || a.size - b.size);
  const out = [];
  let k = 0, pos = 0;
  for (const b of blocks) {
    out.push(...lines.slice(pos, b.start));
    const s = sorted[k++];
    out.push(...lines.slice(s.start, s.end));
    pos = b.end;
  }
  out.push(...lines.slice(pos));
  return out;
}

export function normalizeDom(lines) {
  const rename = uuidNormalizer();
  return orderSprites(lines).map(line => maskGensyms(rename(line).replace(/«r[0-9a-z]+»|:r[0-9a-z]+:/g, '<rid>')));
}

// ---- Similarity ---------------------------------------------------------

// LCS-based similarity of two line sequences: 2*LCS/(|a|+|b|). Falls back to a
// multiset overlap for very large inputs to keep runs fast.
export function sequenceSimilarity(a, b) {
  if (!a.length && !b.length) return 1;
  if (a.length * b.length > 4e7) {
    const counts = new Map();
    for (const x of a) counts.set(x, (counts.get(x) || 0) + 1);
    let common = 0;
    for (const x of b) { const n = counts.get(x); if (n) { common++; counts.set(x, n - 1); } }
    return (2 * common) / (a.length + b.length);
  }
  let prev = new Int32Array(b.length + 1), cur = new Int32Array(b.length + 1);
  for (let i = 1; i <= a.length; i++) {
    for (let j = 1; j <= b.length; j++) cur[j] = a[i - 1] === b[j - 1] ? prev[j - 1] + 1 : Math.max(prev[j], cur[j - 1]);
    [prev, cur] = [cur, prev];
  }
  return (2 * prev[b.length]) / (a.length + b.length);
}

// Myers diff edit script as unified-style lines ('  ' same, '- ' removed, '+ ' added),
// with unchanged runs collapsed to `context` lines around each change.
export function firstDifferences(a, b, limit = 200, context = 2) {
  const n = a.length, m = b.length, max = n + m, v = new Int32Array(2 * max + 2), trace = [];
  let found = false;
  for (let d = 0; d <= max && !found; d++) {
    trace.push(v.slice());
    for (let k = -d; k <= d; k += 2) {
      let x = k === -d || (k !== d && v[max + k - 1] < v[max + k + 1]) ? v[max + k + 1] : v[max + k - 1] + 1;
      let y = x - k;
      while (x < n && y < m && a[x] === b[y]) { x++; y++; }
      v[max + k] = x;
      if (x >= n && y >= m) { found = true; break; }
    }
    if (d > 4000) return ['(diff too large to display)'];
  }
  const script = [];
  let x = n, y = m;
  for (let d = trace.length - 1; d > 0; d--) {
    const vd = trace[d], k = x - y;
    const prevK = k === -d || (k !== d && vd[max + k - 1] < vd[max + k + 1]) ? k + 1 : k - 1;
    const px = vd[max + prevK], py = px - prevK;
    while (x > px && y > py) script.push('  ' + a[--x]), y--;
    if (x === px) script.push('+ ' + b[--y]); else script.push('- ' + a[--x]);
  }
  while (x > 0 && y > 0) script.push('  ' + a[--x]), y--;
  script.reverse();
  const out = [];
  script.forEach((line, i) => {
    const near = script.slice(Math.max(0, i - context), i + context + 1).some(l => l[0] !== ' ');
    if (line[0] !== ' ' || near) out.push(line);
    else if (out.at(-1) !== '  …') out.push('  …');
  });
  return out.slice(0, limit);
}

// Event traces: noise from registration bookkeeping and pointer telemetry is
// dropped before comparison.
const EVENT_NOISE = [/^command\.registry\//, /notify-pointer-pos$/, /^board\.multiplayer\.state\//, /on-mouse-move'?$/, /sync-cursor$/, /record-measurements$/];
// Timer-driven events whose count depends on wall time: a run of them counts
// once.
const EVENT_RUNS = [/auto-pan\.views\/tick$/];
export const significantEvents = events => events
  .filter(e => !EVENT_NOISE.some(re => re.test(e)))
  .filter((e, i, all) => !(i > 0 && all[i - 1] === e && EVENT_RUNS.some(re => re.test(e))));
