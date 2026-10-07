// Compares the data of an object the app saved with what MCP writes for the
// same thing: the same keys, in the same nesting, with the same kinds of
// values. What the client works out when it draws an object (its :gfx, the
// rects of its text, paths, hit boxes) is left out of both, and so are values
// that depend on where and when it was made (ids, positions, order, colors a
// person picked, names and times).

const RENDERED = new Set([
  ':gfx', ':rgfx', ':overlay-gfx', ':hitboxes', ':path', ':baseline-path', ':cont-path', ':untrimmed-path', ':text-rect', ':text-content-rect',
  ':text-anchor', ':ideal-size', ':edges', ':container-rect', ':points', ':from-pos', ':to-pos', ':rect', ':ref-item-deps', ':idx', ':outline-rect', ':connector-rect', ':arrow-position', ':collision-path', ':number-text-rect', ':positions',
]);
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-/;
// Values that differ legitimately between two objects made the same way.
const VALUE_FREE = /(:order|:author-id|-id$|:color$|:card-color$|:text$|:title$|:name$|:url$|:file-name$|:thumbnail-url$|:created|:item-slug$|:thumbnail-path$|:nodes$|:from-rel|:to-rel|:icon-color$|:pos$|:content\/\*\/:content)/;

function flat(x, path, out) {
  if (Array.isArray(x)) { out.set(path, '[]'); return; }
  if (x && typeof x === 'object' && path.endsWith('/:nodes')) { out.set(path, '{}'); return; }
  if (x && typeof x === 'object') {
    out.set(path, '{}');
    for (const k of Object.keys(x).filter(k => !RENDERED.has(k)).sort()) flat(x[k], path + '/' + (UUID.test(k) ? '*' : k), out);
    return;
  }
  out.set(path, typeof x === 'string' && UUID.test(x) ? '<id>' : JSON.stringify(x));
}

// The differences between the app's `client` data and MCP's `mcp` data.
// What the client draws into an object of one kind and nothing else does, or
// what MCP marks for the client to work out (a mind map's agent-written nodes
// are laid out by the page, which then clears the mark).
const DRAWN_BY_KIND = {':w-lorem': [':seed', ':text'], ':mindmap': [':needs-relayout?']};

export function shapeDiff(client, mcp) {
  for (const k of DRAWN_BY_KIND[client[':object-type']] || []) { client = {...client}; mcp = {...mcp}; delete client[k]; delete mcp[k]; }
  const A = new Map(), B = new Map();
  flat(client, '', A); flat(mcp, '', B);
  const out = [];
  for (const [k, v] of A) {
    if (!B.has(k)) out.push(`the app writes ${k}, MCP doesn't`);
    else if (B.get(k) !== v && !VALUE_FREE.test(k)) out.push(`${k}: the app writes ${v}, MCP ${B.get(k)}`);
  }
  for (const k of B.keys()) if (!A.has(k)) out.push(`MCP writes ${k}, the app doesn't`);
  return out;
}
