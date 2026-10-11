// Builds the icon library served under public/s/icons/lucide/ from the Lucide
// icon set (ISC license, npm package lucide-static; its categories come from
// tools/icons/lucide-meta.json, copied from the same release's icon metadata).
//
// The original loads an icon index and per-style/size "partitions" from its own
// CDN (icon.state: nUd, the index at /s/icons/icons_<hash>.json); that data
// cannot be shipped. This writes the same shapes from Lucide:
//
//   index.json            {set-index sets tags icons aliases group-labels
//                          grouped-sets descriptions partitions}
//   <partition>_<hash>.json   icon name -> hiccup (the original's partition files)
//
// Partition names are "<style><size>-<n>": style c (multicolor), g (fill), o
// (outline), as icon.state/deco->prefix (lKd) reads them. Lucide is a 24px
// outline set, so each style has a single 24px partition:
//   o24-0  the strokes in #444 (the color the original's glyphs use, which
//          the draw code replaces with the icon's color)
//   g24-0  the strokes in #444 over their closed shapes filled with #444: solid
//          for an icon of a single shape (a star, a heart), else at 30%, so the
//          lines inside a shape still show (a white "knockout" line, as the
//          original's own filled art has, vanishes on a white or dark ground and
//          turned framed icons such as a calendar into plain boxes)
//   c24-0  strokes in the color of the icon's category
//
//   node tools/build-icons.mjs [path/to/lucide-static]
import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import {fileURLToPath} from 'node:url';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const pkg = path.resolve(process.argv[2] || path.join(root, 'node_modules/lucide-static'));
const out = path.join(root, 'public/s/icons/lucide');
const meta = JSON.parse(fs.readFileSync(path.join(root, 'tools/icons/lucide-meta.json'), 'utf8'));
const nodes = JSON.parse(fs.readFileSync(path.join(pkg, 'icon-nodes.json'), 'utf8'));
const tagsOf = JSON.parse(fs.readFileSync(path.join(pkg, 'tags.json'), 'utf8'));
const version = JSON.parse(fs.readFileSync(path.join(pkg, 'package.json'), 'utf8')).version;

const SIZE = 24;
const INK = '#444';
const SHADE = 0.3;

const closed = (tag, a) => {
  if (['circle', 'rect', 'ellipse', 'polygon'].includes(tag)) return true;
  if (tag === 'path') return /[zZ]\s*$/.test(a.d || '');
  if (tag === 'polyline') {
    const p = (a.points || '').trim().split(/[\s,]+/);
    return p.length >= 6 && p[0] === p[p.length - 2] && p[1] === p[p.length - 1];
  }
  return false;
};

const lineAttrs = {'stroke-width': 2, 'stroke-linecap': 'round', 'stroke-linejoin': 'round'};
const element = (tag, attrs, extra) => [tag, {...attrs, ...extra}];

const outline = (children) =>
  ['g', {fill: 'none', stroke: INK, ...lineAttrs}, ...children.map(([tag, a]) => element(tag, a))];

const filled = (children) => {
  const shapes = children.filter(([tag, a]) => closed(tag, a));
  if (!shapes.length) return outline(children);
  const lone = shapes.length === 1 && children.length === 1;
  return ['g', {fill: 'none', stroke: INK, ...lineAttrs},
    ...children.map(([tag, a]) => closed(tag, a)
      ? element(tag, a, lone ? {fill: INK} : {fill: INK, 'fill-opacity': SHADE})
      : element(tag, a))];
};

// One hue per category, spread around the wheel in the order of the sets.
const catSlugs = Object.keys(meta.categories).sort((a, b) => meta.categories[a].localeCompare(meta.categories[b]));
const hex = (h, s, l) => {
  s /= 100; l /= 100;
  const k = (n) => (n + h / 30) % 12;
  const a = s * Math.min(l, 1 - l);
  const f = (n) => Math.round(255 * (l - a * Math.max(-1, Math.min(k(n) - 3, Math.min(9 - k(n), 1))))).toString(16).padStart(2, '0');
  return '#' + f(0) + f(8) + f(4);
};
const catColor = Object.fromEntries(catSlugs.map((c, i) => [c, hex((i * 137.5) % 360, 62, 46)]));
const OTHER = 'other';
const colorOf = (name) => catColor[(meta.icons[name]?.c || [])[0]] || '#6b7280';

const multicolor = (name, children) => {
  const c = colorOf(name);
  return ['g', {fill: 'none', stroke: c, ...lineAttrs},
    ...children.map(([tag, a]) => closed(tag, a) ? element(tag, a, {fill: c, 'fill-opacity': 0.18}) : element(tag, a))];
};

// Names: every icon of the package; deprecated aliases resolve to their targets.
const names = Object.keys(meta.icons).filter((n) => nodes[n]).sort();
const files = {
  'o24-0': {}, 'g24-0': {}, 'c24-0': {}
};
for (const n of names) {
  files['o24-0'][n] = outline(nodes[n]);
  files['g24-0'][n] = filled(nodes[n]);
  files['c24-0'][n] = multicolor(n, nodes[n]);
}

fs.rmSync(out, {recursive: true, force: true});
fs.mkdirSync(out, {recursive: true});
const partitions = {};
for (const [key, body] of Object.entries(files)) {
  const text = JSON.stringify(body);
  const hash = crypto.createHash('md5').update(text).digest('hex').slice(0, 16);
  const file = `${key}_${hash}.json`;
  fs.writeFileSync(path.join(out, file), text);
  partitions[key] = `/s/icons/lucide/${file}`;
}

// Sets are Lucide's categories (an icon in several categories is in several
// sets); the icons without one go to "Other".
const sets = {};
const setIndex = [];
const setIds = {};
[...catSlugs, OTHER].forEach((slug, i) => {
  const id = String(i + 1);
  setIds[slug] = id;
  setIndex.push(id);
  sets[id] = [slug === OTHER ? 'Other' : meta.categories[slug], [], ['c', 'g', 'o']];
});
for (const n of names) {
  const cs = meta.icons[n].c || [OTHER];
  for (const c of cs) if (setIds[c]) sets[setIds[c]][1].push(n);
}
for (const id of setIndex) sets[id][1].sort();
const emptied = setIndex.filter((id) => !sets[id][1].length);
const liveIndex = setIndex.filter((id) => !emptied.includes(id));
for (const id of emptied) delete sets[id];

// Search words: the icon's name parts, its tags and its category.
const tags = {};
const addTag = (word, name) => {
  const w = word.trim().toLowerCase();
  if (!w) return;
  (tags[w] ||= new Set()).add(name);
};
for (const n of names) {
  for (const part of n.split('-')) addTag(part, n);
  for (const t of tagsOf[n] || []) addTag(t, n);
  for (const c of meta.icons[n].c || []) addTag(meta.categories[c] || c, n);
}

// Names the original's boards and this app use that Lucide spells differently.
const originalNames = JSON.parse(fs.readFileSync(path.join(root, 'tools/icons/original-names.json'), 'utf8'));
delete originalNames._about;
const aliases = {};
for (const n of names) for (const a of meta.icons[n].a || []) if (!meta.icons[a] || !nodes[a]) aliases[a] = n;
for (const [a, target] of Object.entries(originalNames)) {
  const n = names.includes(target) ? target : aliases[target]; // a Lucide alias stands for its icon
  if (!n) throw new Error(`original-names.json: no Lucide icon ${target} for ${a}`);
  if (!names.includes(a) && !aliases[a]) aliases[a] = n;
}

// The original has descriptions only for its architecture-diagram icons, which a placed icon
// takes as its caption; none of Lucide's need one.
const descriptions = {};
const icons = Object.fromEntries(names.map((n) => [n, ['c24-0', 'g24-0', 'o24-0']]));

const index = {
  'set-index': liveIndex,
  sets,
  tags: Object.fromEntries(Object.entries(tags).sort(([a], [b]) => a.localeCompare(b)).map(([k, v]) => [k, [...v].sort()])),
  icons,
  aliases,
  'group-labels': {},
  'grouped-sets': [],
  descriptions,
  partitions,
  source: {name: 'lucide-static', version, license: 'ISC', url: 'https://lucide.dev'}
};
fs.writeFileSync(path.join(out, 'index.json'), JSON.stringify(index));
fs.copyFileSync(path.join(pkg, 'LICENSE'), path.join(out, 'LICENSE'));
console.log(`lucide ${version}: ${names.length} icons, ${liveIndex.length} sets, ${Object.keys(tags).length} search words, ${Object.keys(aliases).length} aliases`);
