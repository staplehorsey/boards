// Scores a board's layout from the geometry the client computed for it
// (window.__boards.geometry(), board.state.geometry): overlapping objects,
// connector labels on other labels or objects, text that overflows its shape,
// connectors running through objects they don't join, near-miss alignment,
// objects spilling out of their section, and section titles wider than their
// section. Lower is better for every count.

const NODE_TYPES = new Set(['shape', 'simple-note', 'text', 'mindmap', 'task', 'stack', 'link', 'attachment', 'code',
  'sequence-diagram', 'w-shape', 'w-button', 'w-input', 'fresh-table', 'icon']);

export const isContainer = o => o.type === 'frame';
export const isNode = o => NODE_TYPES.has(o.type) && o.rect;

export const area = r => Math.max(0, r.width) * Math.max(0, r.height);
export function intersection(a, b) {
  const x0 = Math.max(a.x, b.x), y0 = Math.max(a.y, b.y);
  const x1 = Math.min(a.x + a.width, b.x + b.width), y1 = Math.min(a.y + a.height, b.y + b.height);
  return x1 > x0 && y1 > y0 ? {x: x0, y: y0, width: x1 - x0, height: y1 - y0} : null;
}
const inset = (r, d) => ({x: r.x + d, y: r.y + d, width: r.width - 2 * d, height: r.height - 2 * d});
const contains = (outer, inner, slack = 1) =>
  inner.x >= outer.x - slack && inner.y >= outer.y - slack &&
  inner.x + inner.width <= outer.x + outer.width + slack && inner.y + inner.height <= outer.y + outer.height + slack;

// Whether segment p-q passes through rect r (Liang-Barsky clipping).
export function segmentHitsRect(p, q, r) {
  let t0 = 0, t1 = 1;
  const dx = q.x - p.x, dy = q.y - p.y;
  for (const [pp, qq] of [[-dx, p.x - r.x], [dx, r.x + r.width - p.x], [-dy, p.y - r.y], [dy, r.y + r.height - p.y]]) {
    if (pp === 0) { if (qq < 0) return false; continue; }
    const t = qq / pp;
    if (pp < 0) { if (t > t1) return false; if (t > t0) t0 = t; } else { if (t < t0) return false; if (t < t1) t1 = t; }
  }
  return t1 - t0 > 1e-6;
}

// Whether the text box `c` fits inside shape `o` (by its outline: a diamond's
// rhombus, an ellipse; the rect otherwise).
function textFits(o, c) {
  const r = o.rect;
  const cx = r.x + r.width / 2, cy = r.y + r.height / 2, a = r.width / 2, b = r.height / 2;
  const corners = [[c.x, c.y], [c.x + c.width, c.y], [c.x, c.y + c.height], [c.x + c.width, c.y + c.height]];
  if (o.shape === 'diamond') return corners.every(([x, y]) => Math.abs(x - cx) / a + Math.abs(y - cy) / b <= 1.02);
  if (o.shape === 'ellipse') return corners.every(([x, y]) => ((x - cx) / a) ** 2 + ((y - cy) / b) ** 2 <= 1.04);
  return contains(r, c, 1);
}

export function score(objects) {
  const live = objects.filter(o => !o.deleted);
  const byId = new Map(live.map(o => [o.id, o]));
  const nodes = live.filter(isNode);
  const containers = live.filter(isContainer);
  const connectors = live.filter(o => o.type === 'connector');
  const out = {overlaps: [], labelCollisions: [], textOverflow: [], edgeThroughNodes: [], misaligned: [], outOfSection: [], titleOverflow: []};
  const name = o => `${o.type}${o.shape ? ':' + o.shape : ''} "${(o.text || '').slice(0, 24)}"`;

  // Objects on top of each other (a mind map node's own subtree box excepted).
  for (let i = 0; i < nodes.length; i++) for (let j = i + 1; j < nodes.length; j++) {
    const [a, b] = [nodes[i], nodes[j]];
    if (a.parent === b.id || b.parent === a.id) continue;
    const x = intersection(inset(a.rect, 1), inset(b.rect, 1));
    if (x && area(x) > 4) out.overlaps.push({a: name(a), b: name(b), area: Math.round(area(x))});
  }
  // Connector labels on other labels, on objects, or on section titles.
  const labels = connectors.filter(c => c.labelRect && c.text);
  const titleRects = containers.filter(f => f.textRect && f.text).map(f => ({o: f, r: f.textRect}));
  for (let i = 0; i < labels.length; i++) {
    const a = labels[i];
    for (let j = i + 1; j < labels.length; j++) {
      const x = intersection(labels[j].labelRect, a.labelRect);
      if (x && area(x) > 2) out.labelCollisions.push({a: `label "${a.text}"`, b: `label "${labels[j].text}"`});
    }
    for (const n of nodes) {
      const x = intersection(inset(n.rect, 2), a.labelRect);
      if (x && area(x) > 2) out.labelCollisions.push({a: `label "${a.text}"`, b: name(n)});
    }
    for (const {o, r} of titleRects) if (intersection(r, a.labelRect)) out.labelCollisions.push({a: `label "${a.text}"`, b: `title "${o.text}"`});
  }
  // Text outside its shape.
  for (const o of nodes) {
    if (o.type === 'shape' && o.textContentRect && !textFits(o, o.textContentRect)) out.textOverflow.push(name(o));
  }
  // Connectors running through objects other than their ends (and their ends' sections).
  for (const c of connectors) {
    const pts = c.path || [];
    const ends = new Set([c.from, c.to]);
    for (const n of nodes) {
      if (ends.has(n.id) || n.type === 'sequence-diagram') continue;
      // A mind map's branch lines are its own; text objects are labels, checked too.
      const r = inset(n.rect, 3);
      if (r.width <= 0 || r.height <= 0) continue;
      for (let k = 0; k + 1 < pts.length; k++) {
        if (segmentHitsRect(pts[k], pts[k + 1], r)) { out.edgeThroughNodes.push({connector: `"${c.text || ''}" ${name(byId.get(c.from) || {})}→${name(byId.get(c.to) || {})}`, through: name(n)}); break; }
      }
    }
  }
  // Near misses: two objects of a diagram whose centers or edges are almost, but not quite, in line.
  const shapes = nodes.filter(o => o.type === 'shape' || o.type === 'simple-note');
  for (let i = 0; i < shapes.length; i++) for (let j = i + 1; j < shapes.length; j++) {
    const [a, b] = [shapes[i].rect, shapes[j].rect];
    const close = (u, v) => Math.abs(u - v) > 0.5 && Math.abs(u - v) < 8;
    const cxa = a.x + a.width / 2, cxb = b.x + b.width / 2, cya = a.y + a.height / 2, cyb = b.y + b.height / 2;
    const near = Math.abs(cxa - cxb) < 400 && Math.abs(cya - cyb) < 400;
    if (near && (close(cxa, cxb) || close(cya, cyb))) out.misaligned.push(`${name(shapes[i])} / ${name(shapes[j])}`);
  }
  // Objects in a section that reach out of it; titles wider than their section.
  for (const n of nodes) {
    const p = n.parent && byId.get(n.parent);
    if (p && isContainer(p) && !contains(p.rect, n.rect, 1)) out.outOfSection.push(`${name(n)} out of "${p.text}"`);
  }
  for (const f of containers) {
    if (f.textRect && f.text && f.textRect.width > f.rect.width + 1) out.titleOverflow.push(`"${f.text}" ${f.textRect.width} > ${f.rect.width}`);
  }
  const counts = Object.fromEntries(Object.entries(out).map(([k, v]) => [k, v.length]));
  return {counts, details: out};
}

// The stored geometry (what get_board answers) against the client's: objects
// whose rect differs by more than a pixel.
export function storedMismatch(stored, client) {
  const byId = new Map(client.map(o => [o.id, o]));
  const bad = [];
  for (const s of stored) {
    const c = byId.get(s.id);
    if (!c || !c.rect || s.type === 'connector' || s.type === 'sequence_diagram') continue;
    const d = Math.max(Math.abs(s.x - c.rect.x), Math.abs(s.y - c.rect.y), Math.abs(s.width - c.rect.width), Math.abs(s.height - c.rect.height));
    if (d > 1) bad.push({id: s.id, type: s.type, text: (s.text || '').slice(0, 24), stored: [s.x, s.y, s.width, s.height], client: [c.rect.x, c.rect.y, c.rect.width, c.rect.height]});
  }
  return bad;
}
