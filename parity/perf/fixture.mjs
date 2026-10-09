// A library of one board holding `n` sticky notes in a grid, derived from
// parity/fixtures/basic.json (its sticky, without the drawing it was saved
// with, so each build draws the notes itself). Both builds boot from it.
import {readFileSync} from 'node:fs';
import path from 'node:path';
import transit from 'transit-js';
import {ROOT} from '../lib/harness.mjs';

const kw = transit.keyword;
const reader = transit.reader('json', {handlers: {DateTime: v => ({__dt: String(v)}), paper: v => ({__paper: v})}});
const writer = transit.writer('json', {handlers: transit.map([Object, transit.makeWriteHandler({
  tag: v => (v.__dt ? 'DateTime' : 'paper'), rep: v => v.__dt ?? v.__paper, stringRep: v => v.__dt ?? v.__paper})])});

let counter = 0;
const uuid = () => transit.uuid(`00000000-0000-4000-8000-${(++counter).toString(16).padStart(12, '0')}`);
const rect = (x, y, w, h) => transit.map([kw('x'), x, kw('y'), y, kw('width'), w, kw('height'), h]);

// The saved drawing `gfx` moved by (dx, dy).
const XS = new Set(['x', 'cx']), YS = new Set(['y', 'cy']);
function translate(gfx, dx, dy, text) {
  if (Array.isArray(gfx)) return gfx.map(g => translate(g, dx, dy, text));
  if (gfx === 'Fixture sticky') return text;
  if (transit.isMap(gfx)) {
    const m = transit.map();
    gfx.forEach((v, k) => m.set(k, typeof v === 'number' && XS.has(k.name()) ? v + dx
                                 : typeof v === 'number' && YS.has(k.name()) ? v + dy : translate(v, dx, dy, text)));
    return m;
  }
  return gfx;
}

// Notes (240 square, as basic's) in rows of `cols`, `gap` apart, from (x0, y0) on the board,
// the board shown at `scale` (the saved view keeps its inverse).
export function stickyFixture(n, {cols = 10, gap = 20, x0 = 40, y0 = 40, scale = 0.5} = {}) {
  const size = 240;
  counter = 0;
  const basic = JSON.parse(readFileSync(path.join(ROOT, 'parity/fixtures/basic.json'), 'utf8'));
  const items = reader.read(basic.data);
  const type = it => String(it.get(kw('item-type')));
  const objType = it => String(it.get(kw('data'))?.get(kw('object-type')));
  const sticky = items.find(it => type(it) === ':object' && objType(it) === ':simple-note');
  const kept = items.filter(it => type(it) !== ':object');
  const layout = [];
  for (let i = 0; i < n; i++) {
    const x = x0 + (i % cols) * (size + gap), y = y0 + Math.floor(i / cols) * (size + gap);
    const o = transit.map();
    sticky.forEach((v, k) => o.set(k, v));
    o.set(kw('item-id'), uuid());
    const data = transit.map();
    sticky.get(kw('data')).forEach((v, k) => data.set(k, v));
    const dx = x - 324, dy = y - 252;
    data.set(kw('gfx'), translate(data.get(kw('gfx')), dx, dy, `Note ${i}`));
    data.set(kw('rect'), rect(x, y, size, size));
    data.set(kw('text-rect'), translate(data.get(kw('text-rect')), dx, dy));
    data.set(kw('order'), [i + 1]);
    const content = transit.map();
    data.get(kw('content')).forEach(block => content.set(uuid(), translate(block, dx, dy, `Note ${i}`)));
    data.set(kw('content'), content);
    o.set(kw('data'), data);
    kept.push(o);
    layout.push({x, y, width: size, height: size});
  }
  basic.data = writer.write(kept);
  basic.userData = basic.userData.replace('"~:zoom",1,', `"~:zoom",${1 / scale},`);
  return {fixture: JSON.stringify(basic), layout};
}
