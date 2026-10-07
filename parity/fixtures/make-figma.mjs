// Makes the Figma/FigJam clipboard fixtures (parity/fixtures/figma-*.clip.json): the HTML FigJam writes on
// copy, with a `fig-kiwi` binary (a kiwi schema and a kiwi message, each deflated) in a data-buffer span and
// the file's metadata in a data-metadata span. The schema here has only the fields the samples use; the real
// one has hundreds, and travels in the binary the same way.
//   node parity/fixtures/make-figma.mjs
import fs from 'node:fs';
import path from 'node:path';
import zlib from 'node:zlib';
import {fileURLToPath} from 'node:url';

const here = path.dirname(fileURLToPath(import.meta.url));

// ---------------------------------------------------------------------------------------------- kiwi
const BUILTIN = {bool: -1, byte: -2, int: -3, uint: -4, float: -5, string: -6, int64: -7, uint64: -8};

class Out {
  constructor() { this.b = []; }
  byte(v) { this.b.push(v & 255); }
  uint(v) { while (v > 127) { this.b.push((v & 127) | 128); v = Math.floor(v / 128); } this.b.push(v); }
  int(v) { this.uint(v < 0 ? (-v) * 2 - 1 : v * 2); }
  float(v) {
    if (v === 0) return this.byte(0);
    const dv = new DataView(new ArrayBuffer(4));
    dv.setFloat32(0, v, true);
    const bits = dv.getUint32(0, true);
    const m = ((bits << 9) | (bits >>> 23)) >>> 0;
    for (let i = 0; i < 4; i++) this.byte((m >>> (8 * i)) & 255);
  }
  string(s) { for (const x of Buffer.from(s, 'utf8')) this.b.push(x); this.b.push(0); }
  bytes() { return Uint8Array.from(this.b); }
}

function schemaBytes(defs) {
  const o = new Out();
  const index = Object.fromEntries(defs.map((d, i) => [d.name, i]));
  o.uint(defs.length);
  for (const d of defs) {
    o.string(d.name);
    o.byte(d.kind);
    o.uint(d.fields.length);
    for (const f of d.fields) {
      o.string(f.name);
      o.int(f.type in BUILTIN ? BUILTIN[f.type] : index[f.type]);
      o.byte(f.array ? 1 : 0);
      o.uint(f.id);
    }
  }
  return o.bytes();
}

function encode(defs, typeName, value, o = new Out()) {
  const index = Object.fromEntries(defs.map((d, i) => [d.name, i]));
  const one = (type, v) => {
    if (type in BUILTIN) {
      switch (type) {
        case 'bool': return o.byte(v ? 1 : 0);
        case 'byte': return o.byte(v);
        case 'int': return o.int(v);
        case 'uint': return o.uint(v);
        case 'float': return o.float(v);
        case 'string': return o.string(v);
        default: throw new Error('no 64 bit here');
      }
    }
    const d = defs[index[type]];
    if (!d) throw new Error('no type ' + type);
    if (d.kind === 0) { const f = d.fields.find(f => f.name === v); if (!f) throw new Error(`no ${v} in ${type}`); return o.uint(f.id); }
    if (d.kind === 1) { for (const f of d.fields) field(f, v[f.name]); return; }
    for (const f of d.fields) {
      if (v[f.name] === undefined) continue;
      o.uint(f.id);
      field(f, v[f.name]);
    }
    o.uint(0);
  };
  const field = (f, v) => {
    if (f.array) { o.uint(v.length); for (const x of v) one(f.type, x); } else one(f.type, v);
  };
  one(typeName, value);
  return o.bytes();
}

// ---------------------------------------------------------------------------------------------- the schema
let id = 0;
const f = (name, type, array = false) => ({name, type, array, id: ++id});
const enumOf = (name, ...names) => ({name, kind: 0, fields: names.map((n, i) => ({name: n, type: 'uint', array: false, id: i}))});
const struct = (name, ...fields) => { id = 0; return {name, kind: 1, fields: fields.map(([n, t, a]) => ({name: n, type: t, array: !!a, id: ++id}))}; };
const message = (name, ...fields) => { id = 0; return {name, kind: 2, fields: fields.map(([n, t, a]) => f(n, t, a))}; };

export const DEFS = [
  enumOf('MessageType', 'JOIN_START', 'NODE_CHANGES'),
  enumOf('EditorType', 'DESIGN', 'WHITEBOARD'),
  enumOf('NodeType', 'NONE', 'DOCUMENT', 'CANVAS', 'GROUP', 'FRAME', 'SECTION', 'STICKY', 'SHAPE_WITH_TEXT', 'TEXT', 'CONNECTOR', 'TABLE', 'WIDGET', 'STAMP', 'CODE_BLOCK', 'VECTOR'),
  enumOf('PaintType', 'SOLID', 'IMAGE'),
  enumOf('Align', 'LEFT', 'CENTER', 'RIGHT'),
  enumOf('VAlign', 'TOP', 'CENTER', 'BOTTOM'),
  enumOf('TextAutoResize', 'NONE', 'WIDTH_AND_HEIGHT', 'HEIGHT'),
  enumOf('Magnet', 'NONE', 'AUTO', 'TOP', 'LEFT', 'BOTTOM', 'RIGHT', 'CENTER'),
  enumOf('ConnectorLineStyle', 'ELBOWED', 'STRAIGHT', 'CURVED'),
  enumOf('ConnectorCap', 'NONE', 'ARROW_LINES', 'ARROW_EQUILATERAL', 'TRIANGLE_FILLED', 'DIAMOND_FILLED', 'CIRCLE_FILLED', 'ERD_MANY', 'ERD_ONE', 'ROUND', 'SQUARE'),
  enumOf('ShapeType', 'SQUARE', 'ELLIPSE', 'DIAMOND', 'TRIANGLE_UP', 'TRIANGLE_DOWN', 'ROUNDED_RECTANGLE', 'PARALLELOGRAM_RIGHT', 'PARALLELOGRAM_LEFT', 'ENG_DATABASE', 'HEXAGON', 'STAR', 'TRAPEZOID'),
  enumOf('TextDecoration', 'NONE', 'UNDERLINE', 'STRIKETHROUGH'),
  enumOf('LineType', 'PLAIN', 'HEADER', 'UNORDERED_LIST', 'ORDERED_LIST'),
  enumOf('Phase', 'CREATED', 'REMOVED'),
  struct('GUID', ['sessionID', 'uint'], ['localID', 'uint']),
  struct('ParentIndex', ['guid', 'GUID'], ['position', 'string']),
  struct('Vector', ['x', 'float'], ['y', 'float']),
  struct('Matrix', ['m00', 'float'], ['m01', 'float'], ['m02', 'float'], ['m10', 'float'], ['m11', 'float'], ['m12', 'float']),
  struct('Color', ['r', 'float'], ['g', 'float'], ['b', 'float'], ['a', 'float']),
  message('Paint', ['type', 'PaintType'], ['color', 'Color'], ['opacity', 'float'], ['visible', 'bool']),
  struct('FontName', ['family', 'string'], ['style', 'string']),
  message('Hyperlink', ['url', 'string']),
  message('StyleOverride', ['styleID', 'uint'], ['fontSize', 'float'], ['fontName', 'FontName'], ['textDecoration', 'TextDecoration'], ['hyperlink', 'Hyperlink']),
  message('TextLine', ['lineType', 'LineType'], ['indentationLevel', 'uint']),
  message('TextData', ['characters', 'string'], ['characterStyleIDs', 'uint', true], ['styleOverrideTable', 'StyleOverride', true], ['lines', 'TextLine', true]),
  message('Endpoint', ['endpointNodeID', 'GUID'], ['magnet', 'Magnet'], ['position', 'Vector'], ['relativePosition', 'Vector']),
  message('GuidPath', ['guids', 'GUID', true]),
  message('StyleEntry', ['styleID', 'uint'], ['strokeCap', 'ConnectorCap']),
  message('VectorData', ['vectorNetworkBlob', 'uint'], ['styleOverrideTable', 'StyleEntry', true]),
  message('Override', ['guidPath', 'GuidPath'], ['fillPaints', 'Paint', true], ['strokePaints', 'Paint', true], ['strokeWeight', 'float'],
    ['dashPattern', 'float', true], ['textData', 'TextData'], ['fontSize', 'float'], ['textAlignHorizontal', 'Align'],
    ['textAlignVertical', 'VAlign'], ['vectorData', 'VectorData'], ['transform', 'Matrix']),
  message('Generated', ['overrides', 'Override', true]),
  message('Blob', ['bytes', 'byte', true]),
  message('NodeChange', ['guid', 'GUID'], ['phase', 'Phase'], ['parentIndex', 'ParentIndex'], ['type', 'NodeType'], ['name', 'string'],
    ['visible', 'bool'], ['size', 'Vector'], ['transform', 'Matrix'], ['fillPaints', 'Paint', true], ['strokePaints', 'Paint', true],
    ['strokeWeight', 'float'], ['dashPattern', 'float', true], ['textData', 'TextData'], ['fontSize', 'float'], ['fontName', 'FontName'],
    ['textAlignHorizontal', 'Align'], ['textAlignVertical', 'VAlign'], ['textAutoResize', 'TextAutoResize'], ['shapeWithTextType', 'ShapeType'],
    ['connectorStart', 'Endpoint'], ['connectorEnd', 'Endpoint'], ['connectorLineStyle', 'ConnectorLineStyle'],
    ['connectorStartCap', 'ConnectorCap'], ['connectorEndCap', 'ConnectorCap'], ['resizeToFit', 'bool'], ['codeBlockLanguage', 'string'],
    ['nodeGenerationData', 'Generated'], ['derivedImmutableFrameData', 'Generated']),
  struct('Region', ['nodes', 'GUID', true]),
  message('Message', ['type', 'MessageType'], ['nodeChanges', 'NodeChange', true], ['pasteEditorType', 'EditorType'], ['clipboardSelectionRegions', 'Region', true],
    ['blobs', 'Blob', true])
];

// ---------------------------------------------------------------------------------------------- the container
export function figmaHtml(nodes, roots, {editorType = 'figjam', blobs = [], defs = DEFS} = {}) {
  const message = {
    type: 'NODE_CHANGES', pasteEditorType: 'WHITEBOARD',
    nodeChanges: nodes,
    clipboardSelectionRegions: [{nodes: roots}],
    ...(blobs.length ? {blobs: blobs.map(b => ({bytes: Array.from(b)}))} : {})
  };
  const schema = zlib.deflateRawSync(schemaBytes(defs));
  const data = zlib.deflateRawSync(encode(defs, 'Message', message));
  const head = Buffer.alloc(12);
  head.write('fig-kiwi', 0, 'latin1');
  head.writeUInt32LE(20, 8);
  const len = n => { const b = Buffer.alloc(4); b.writeUInt32LE(n); return b; };
  const bin = Buffer.concat([head, len(schema.length), schema, len(data.length), data]);
  const meta = Buffer.from(JSON.stringify({fileKey: 'abc123', pasteID: 1234, dataType: 'scene', editorType})).toString('base64');
  return `<meta charset="utf-8"><span data-metadata="<!--(figmeta)${meta}(/figmeta)-->"></span><span data-buffer="<!--(figma)${bin.toString('base64')}(/figma)-->"></span><span style="white-space:pre-wrap;"> </span>`;
}

// ---------------------------------------------------------------------------------------------- nodes
const guid = n => ({sessionID: 7, localID: n});
const identity = (x, y) => ({m00: 1, m01: 0, m02: x, m10: 0, m11: 1, m12: y});
const rgb = (r, g, b) => ({type: 'SOLID', color: {r: r / 255, g: g / 255, b: b / 255, a: 1}, opacity: 1, visible: true});
let pos = 0;
const position = () => String.fromCharCode(33 + pos++);

export function node(n, type, {parent = 0, x = 0, y = 0, w = 100, h = 100, ...rest}) {
  return {guid: guid(n), phase: 'CREATED', parentIndex: {guid: guid(parent), position: position()}, type, name: `${type} ${n}`, visible: true,
    size: {x: w, y: h}, transform: identity(x, y), ...rest};
}
export const text = (chars, extra = {}) => ({textData: {characters: chars, characterStyleIDs: [...chars].map(() => 0), styleOverrideTable: [], lines: chars.split('\n').map(() => ({lineType: 'PLAIN', indentationLevel: 0}))}, ...extra});
export {guid, rgb};

export function save(name, nodes, roots, plain = '', opts = {}) {
  fs.writeFileSync(path.join(here, `${name}.clip.json`), JSON.stringify({text: plain, html: figmaHtml(nodes, roots.map(guid), opts)}, null, 1));
}

// A node of the size (w, h) whose center is at (cx, cy), turned by `deg` degrees about it.
export function turned(cx, cy, w, h, deg) {
  const a = deg * Math.PI / 180, c = Math.cos(a), s = Math.sin(a);
  return {x: cx - (c * w / 2 - s * h / 2), y: cy - (s * w / 2 + c * h / 2), transform: {m00: c, m01: -s, m02: cx - (c * w / 2 - s * h / 2), m10: s, m11: c, m12: cy - (s * w / 2 + c * h / 2)}, w, h};
}

// A vector network (what a connector's line is made of): vertices {style x y}, edges {style a b out in}.
export function network(vertices, edges) {
  const buf = Buffer.alloc(12 + vertices.length * 12 + edges.length * 28);
  buf.writeUInt32LE(vertices.length, 0);
  buf.writeUInt32LE(edges.length, 4);
  vertices.forEach((v, i) => { const at = 12 + i * 12; buf.writeUInt32LE(v.style, at); buf.writeFloatLE(v.x, at + 4); buf.writeFloatLE(v.y, at + 8); });
  edges.forEach((e, j) => {
    const at = 12 + vertices.length * 12 + j * 28;
    buf.writeUInt32LE(e.style ?? 0, at); buf.writeUInt32LE(e.a, at + 4);
    buf.writeFloatLE(e.out?.[0] ?? 0, at + 8); buf.writeFloatLE(e.out?.[1] ?? 0, at + 12);
    buf.writeUInt32LE(e.b, at + 16);
    buf.writeFloatLE(e.in?.[0] ?? 0, at + 20); buf.writeFloatLE(e.in?.[1] ?? 0, at + 24);
  });
  return Uint8Array.from(buf);
}

// The line of a connector from (0,0) to (w,h) of its own space, as it is in FigJam: a blob, in an override.
export function line(blobs, startCap, endCap, from, to, handles) {
  blobs.push(network([{style: 1, x: from[0], y: from[1]}, {style: 2, x: to[0], y: to[1]}], [{a: 0, b: 1, out: handles?.[0], in: handles?.[1]}]));
  return {overrides: [{guidPath: {guids: [{sessionID: 4e7, localID: 0}]}, transform: identity(0, 0),
    vectorData: {vectorNetworkBlob: blobs.length - 1, styleOverrideTable: [{styleID: 1, strokeCap: startCap}, {styleID: 2, strokeCap: endCap}]}}]};
}

// The text of a node: parts [text, styleID], the style of each character, a line a \n. `lines` the types of lines.
export function rich(parts, {lines, table = [], extra = {}} = {}) {
  const chars = parts.map(p => p[0]).join('');
  const ids = parts.flatMap(([t, s]) => [...t].map(() => s || 0));
  const count = chars.split('\n').length;
  return {textData: {characters: chars, characterStyleIDs: ids, styleOverrideTable: table,
    lines: Array.from({length: count}, (_, i) => lines?.[i] || {lineType: 'PLAIN', indentationLevel: 0})}, ...extra};
}

// ---------------------------------------------------------------------------------------------- the samples
const COLORS = {
  yellow: rgb(255, 201, 67), orange: rgb(255, 166, 41), red: rgb(255, 133, 119), pink: rgb(255, 173, 229), violet: rgb(205, 180, 255),
  blue: rgb(61, 173, 255), teal: rgb(0, 195, 190), green: rgb(102, 213, 117), grey: rgb(179, 179, 179), black: rgb(30, 30, 30),
  white: rgb(255, 255, 255), lightgrey: rgb(230, 230, 230), lightblue: rgb(194, 228, 255)
};

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  // Sticky notes, shapes, text and a connector.
  pos = 0;
  save('figma-basic', [
    node(1, 'STICKY', {x: 0, y: 0, w: 240, h: 240, fillPaints: [rgb(255, 224, 140)], ...text('Buy milk', {fontSize: 24, textAlignHorizontal: 'CENTER', textAlignVertical: 'CENTER'})}),
    node(2, 'SHAPE_WITH_TEXT', {x: 400, y: 20, w: 200, h: 120, shapeWithTextType: 'ROUNDED_RECTANGLE', fillPaints: [rgb(165, 214, 255)], strokePaints: [rgb(30, 30, 30)], strokeWeight: 2,
      ...text('Done', {fontSize: 20})}),
    node(3, 'TEXT', {x: 0, y: 300, w: 300, h: 40, ...text('A heading', {fontSize: 32, textAlignHorizontal: 'LEFT', textAutoResize: 'WIDTH_AND_HEIGHT'})}),
    node(4, 'CONNECTOR', {x: 240, y: 120, w: 160, h: 0, connectorLineStyle: 'STRAIGHT', strokePaints: [rgb(30, 30, 30)], strokeWeight: 2,
      connectorStart: {endpointNodeID: guid(1), magnet: 'RIGHT'}, connectorEnd: {endpointNodeID: guid(2), magnet: 'LEFT'}, connectorEndCap: 'ARROW_LINES'})
  ], [1, 2, 3, 4], 'Buy milk');

  // Every kind of shape, filled, outlined, dashed or neither, upright and turned.
  pos = 0;
  {
    const kinds = ['SQUARE', 'ELLIPSE', 'DIAMOND', 'TRIANGLE_UP', 'TRIANGLE_DOWN', 'ROUNDED_RECTANGLE', 'PARALLELOGRAM_RIGHT', 'PARALLELOGRAM_LEFT', 'ENG_DATABASE', 'HEXAGON', 'STAR', 'TRAPEZOID'];
    const fills = ['yellow', 'orange', 'red', 'pink', 'violet', 'blue', 'teal', 'green', 'grey', 'black', 'white', 'lightgrey'];
    const nodes = kinds.map((k, i) => node(i + 1, 'SHAPE_WITH_TEXT', {x: (i % 4) * 320, y: Math.floor(i / 4) * 260, w: 260, h: 200, shapeWithTextType: k,
      fillPaints: [COLORS[fills[i]]], strokePaints: [COLORS.black], strokeWeight: i % 3 === 0 ? 0 : 2, dashPattern: i % 5 === 1 ? [8, 4] : undefined,
      ...text(k.slice(0, 6), {fontSize: 20, textAlignHorizontal: 'CENTER', textAlignVertical: 'CENTER'})}));
    // no fill (an outline), no stroke or fill, and fill only.
    nodes.push(node(13, 'SHAPE_WITH_TEXT', {x: 0, y: 800, w: 260, h: 160, shapeWithTextType: 'ELLIPSE', fillPaints: [], strokePaints: [COLORS.blue], strokeWeight: 3, ...text('line', {fontSize: 18})}));
    nodes.push(node(14, 'SHAPE_WITH_TEXT', {x: 320, y: 800, w: 260, h: 160, shapeWithTextType: 'SQUARE', fillPaints: [], strokePaints: [], strokeWeight: 0, ...text('bare', {fontSize: 18})}));
    nodes.push(node(15, 'SHAPE_WITH_TEXT', {x: 640, y: 800, w: 260, h: 160, shapeWithTextType: 'SQUARE', fillPaints: [rgb(200, 90, 30)], strokePaints: [], strokeWeight: 0, ...text('rust', {fontSize: 18})}));
    // turned: a quarter turn, a half, three quarters, one that snaps to a quarter and one to none.
    const t = (n, cx, cy, deg, kind) => node(n, 'SHAPE_WITH_TEXT', {...turned(cx, cy, 240, 120, deg), shapeWithTextType: kind, fillPaints: [COLORS.lightblue], strokePaints: [COLORS.black], strokeWeight: 2, ...text(`${deg}`, {fontSize: 18})});
    nodes.push(t(16, 1500, 100, 90, 'SQUARE'), t(17, 1500, 360, 180, 'TRAPEZOID'), t(18, 1500, 620, 270, 'HEXAGON'), t(19, 1500, 900, 35, 'ROUNDED_RECTANGLE'), t(20, 1500, 1160, 55, 'ELLIPSE'));
    save('figma-shapes', nodes, nodes.map((_, i) => i + 1), '');
  }

  // Sticky notes of colors, text with its alignments and a turned sticky and text.
  pos = 0;
  {
    const names = ['yellow', 'orange', 'red', 'pink', 'violet', 'blue', 'teal', 'green', 'grey', 'white', 'lightgrey', 'black'];
    const nodes = names.map((c, i) => node(i + 1, 'STICKY', {x: (i % 4) * 280, y: Math.floor(i / 4) * 280, w: 240, h: 240, fillPaints: [COLORS[c]],
      ...text(`Note ${c}`, {fontSize: 22, textAlignHorizontal: ['LEFT', 'CENTER', 'RIGHT'][i % 3], textAlignVertical: ['TOP', 'CENTER', 'BOTTOM'][(i + 1) % 3]})}));
    nodes.push(node(13, 'TEXT', {x: 0, y: 900, w: 400, h: 50, fillPaints: [COLORS.red], ...text('Right text', {fontSize: 36, textAlignHorizontal: 'RIGHT', textAutoResize: 'HEIGHT'})}));
    nodes.push(node(14, 'TEXT', {x: 500, y: 900, w: 300, h: 40, fillPaints: [COLORS.blue], ...text('Tiny', {fontSize: 12, textAlignHorizontal: 'LEFT', textAutoResize: 'WIDTH_AND_HEIGHT'})}));
    nodes.push(node(15, 'TEXT', {x: 900, y: 900, w: 500, h: 120, ...text('Huge words here', {fontSize: 96, textAlignHorizontal: 'LEFT', textAutoResize: 'NONE'})}));
    nodes.push(node(16, 'STICKY', {...turned(1300, 300, 240, 240, 20), fillPaints: [COLORS.green], ...text('Tilted', {fontSize: 22, textAlignHorizontal: 'CENTER', textAlignVertical: 'CENTER'})}));
    nodes.push(node(17, 'TEXT', {...turned(1300, 700, 300, 40, -15), fillPaints: [COLORS.violet], ...text('Tilted text', {fontSize: 28, textAlignHorizontal: 'LEFT', textAutoResize: 'WIDTH_AND_HEIGHT'})}));
    nodes.push(node(18, 'STICKY', {x: 1500, y: 0, w: 240, h: 240, fillPaints: [COLORS.yellow]}));
    nodes.push(node(19, 'STICKY', {x: 1500, y: 300, w: 240, h: 240, visible: false, fillPaints: [COLORS.pink], ...text('Hidden', {fontSize: 22})}));
    save('figma-stickies', nodes, nodes.map((_, i) => i + 1), '');
  }

  // Text: bold, italic, underline, strikethrough, links, headings, lists and sizes.
  pos = 0;
  {
    const table = [
      {styleID: 1, fontName: {family: 'Inter', style: 'Bold'}},
      {styleID: 2, fontName: {family: 'Inter', style: 'Italic'}},
      {styleID: 3, fontName: {family: 'Inter', style: 'Bold Italic'}},
      {styleID: 4, textDecoration: 'UNDERLINE'},
      {styleID: 5, textDecoration: 'STRIKETHROUGH'},
      {styleID: 6, hyperlink: {url: 'https://example.com/a'}},
      {styleID: 7, fontSize: 40},
      {styleID: 8, hyperlink: {url: 'javascript:alert(1)'}}
    ];
    const L = (lineType, indentationLevel = 0) => ({lineType, indentationLevel});
    const nodes = [
      node(1, 'TEXT', {x: 0, y: 0, w: 500, h: 200, fontSize: 20, textAutoResize: 'HEIGHT', ...rich([['plain ', 0], ['bold ', 1], ['italic ', 2], ['both ', 3], ['under ', 4], ['strike ', 5], ['link ', 6], ['bad', 8]], {table})}),
      node(2, 'TEXT', {x: 0, y: 300, w: 500, h: 300, fontSize: 20, textAutoResize: 'HEIGHT',
        ...rich([['Heading\n', 0], ['one\n', 0], ['two\n', 0], ['deep\n', 0], ['first\n', 0], ['second\n', 0], ['after', 0]],
          {table, lines: [L('HEADER'), L('UNORDERED_LIST', 1), L('UNORDERED_LIST', 1), L('UNORDERED_LIST', 2), L('ORDERED_LIST', 1), L('ORDERED_LIST', 1), L('PLAIN')]})}),
      node(3, 'SHAPE_WITH_TEXT', {x: 600, y: 0, w: 400, h: 240, shapeWithTextType: 'SQUARE', fillPaints: [COLORS.lightblue], strokePaints: [COLORS.black], strokeWeight: 2, fontSize: 20,
        ...rich([['soft return ', 0], ['and a ', 0], ['big', 7], [' size\nnext', 0]], {table})}),
      node(4, 'STICKY', {x: 600, y: 300, w: 240, h: 240, fillPaints: [COLORS.yellow], fontSize: 18, textAlignHorizontal: 'LEFT', textAlignVertical: 'TOP',
        ...rich([['Sticky ', 0], ['bold', 1], ['\nline two\nline three', 0]], {table})}),
      node(5, 'TEXT', {x: 900, y: 300, w: 300, h: 100, fontSize: 16, textAutoResize: 'NONE', ...rich([['', 0]])}),
      node(6, 'TEXT', {x: 900, y: 500, w: 400, h: 100, fontSize: 24, textAutoResize: 'HEIGHT', ...rich([['emoji \u{1F600} and é́ text', 0]])})
    ];
    save('figma-text', nodes, nodes.map((_, i) => i + 1), '');
  }

  // Sections, frames and groups, with what lies in them, nested; and what is made of an auto layout frame.
  pos = 0;
  {
    const nodes = [
      node(1, 'SECTION', {x: 0, y: 0, w: 900, h: 600, name: 'Plan', fillPaints: [COLORS.lightblue]}),
      node(2, 'STICKY', {parent: 1, x: 40, y: 80, w: 240, h: 240, fillPaints: [COLORS.yellow], ...text('In the section', {fontSize: 20, textAlignHorizontal: 'CENTER', textAlignVertical: 'CENTER'})}),
      node(3, 'SHAPE_WITH_TEXT', {parent: 1, x: 340, y: 100, w: 260, h: 140, shapeWithTextType: 'ELLIPSE', fillPaints: [COLORS.green], ...text('Also in', {fontSize: 20})}),
      node(4, 'FRAME', {parent: 1, x: 40, y: 360, w: 400, h: 200, name: 'Inner', fillPaints: [COLORS.white]}),
      node(5, 'TEXT', {parent: 4, x: 20, y: 20, w: 200, h: 40, ...text('In the frame', {fontSize: 24, textAutoResize: 'WIDTH_AND_HEIGHT'})}),
      node(6, 'GROUP', {parent: 1, x: 640, y: 360, w: 220, h: 200, name: 'A group'}),
      node(7, 'STICKY', {parent: 6, x: 0, y: 0, w: 100, h: 100, fillPaints: [COLORS.pink], ...text('g1', {fontSize: 16})}),
      node(8, 'STICKY', {parent: 6, x: 120, y: 100, w: 100, h: 100, fillPaints: [COLORS.violet], ...text('g2', {fontSize: 16})}),
      node(9, 'FRAME', {x: 1000, y: 0, w: 400, h: 300, name: 'Plain frame', fillPaints: [COLORS.lightgrey]}),
      node(10, 'STICKY', {parent: 9, x: 40, y: 40, w: 160, h: 160, fillPaints: [COLORS.orange], ...text('frame', {fontSize: 16})}),
      node(11, 'FRAME', {x: 1000, y: 400, w: 300, h: 200, name: 'Auto', resizeToFit: true, fillPaints: []}),
      node(12, 'STICKY', {parent: 11, x: 10, y: 10, w: 120, h: 120, fillPaints: [COLORS.red], ...text('auto', {fontSize: 16})}),
      node(13, 'GROUP', {x: 1500, y: 0, w: 200, h: 200, name: 'Empty'}),
      node(14, 'STICKY', {x: 1500, y: 300, w: 200, h: 200, fillPaints: [COLORS.teal], ...text('outside', {fontSize: 16})}),
      node(15, 'CONNECTOR', {parent: 1, x: 280, y: 200, w: 60, h: 0, connectorLineStyle: 'STRAIGHT', strokePaints: [COLORS.black], strokeWeight: 2,
        connectorStart: {endpointNodeID: guid(2), magnet: 'RIGHT'}, connectorEnd: {endpointNodeID: guid(3), magnet: 'LEFT'}, connectorEndCap: 'ARROW_LINES'}),
      node(16, 'FRAME', {x: 1500, y: 600, w: 300, h: 200, name: 'Another', fillPaints: [COLORS.lightblue]})
    ];
    save('figma-sections', nodes, [1, 9, 11, 13, 14, 16], '');
  }

  // Connectors: elbows, caps, free ends, dashes, labels and curves.
  pos = 0;
  {
    const blobs = [];
    const box = (n, x, y, kind = 'SQUARE', color = 'lightblue') => node(n, 'SHAPE_WITH_TEXT', {x, y, w: 200, h: 120, shapeWithTextType: kind, fillPaints: [COLORS[color]], strokePaints: [COLORS.black], strokeWeight: 2, ...text(`n${n}`, {fontSize: 20})});
    const link = (n, from, to, extra = {}) => node(n, 'CONNECTOR', {x: 0, y: 0, w: 10, h: 10, strokePaints: [COLORS.black], strokeWeight: 2, connectorLineStyle: 'STRAIGHT',
      connectorStart: {endpointNodeID: guid(from[0]), magnet: from[1]}, connectorEnd: {endpointNodeID: guid(to[0]), magnet: to[1]}, ...extra});
    const nodes = [
      box(1, 0, 0), box(2, 400, 0), box(3, 0, 300), box(4, 400, 300, 'ELLIPSE'), box(5, 800, 0, 'DIAMOND', 'yellow'), box(6, 800, 300, 'HEXAGON', 'green'),
      link(7, [1, 'RIGHT'], [2, 'LEFT'], {connectorEndCap: 'ARROW_LINES'}),
      link(8, [1, 'BOTTOM'], [3, 'TOP'], {connectorLineStyle: 'ELBOWED', connectorStartCap: 'ERD_MANY', connectorEndCap: 'DIAMOND_FILLED'}),
      link(9, [2, 'BOTTOM'], [4, 'TOP'], {connectorStartCap: 'CIRCLE_FILLED', connectorEndCap: 'TRIANGLE_FILLED', strokePaints: [COLORS.red], dashPattern: [6, 6]}),
      link(10, [3, 'RIGHT'], [4, 'LEFT'], {connectorEndCap: 'ERD_ONE', connectorStartCap: 'ROUND', strokePaints: [COLORS.blue]}),
      link(11, [2, 'RIGHT'], [5, 'LEFT'], {connectorLineStyle: 'ELBOWED', connectorEndCap: 'ARROW_EQUILATERAL', ...text('label', {fontSize: 16})}),
      // joined without a magnet: the line says where.
      node(12, 'CONNECTOR', {x: 100, y: 120, w: 0, h: 180, strokePaints: [COLORS.teal], strokeWeight: 3, connectorLineStyle: 'STRAIGHT', connectorStartCap: 'NONE', connectorEndCap: 'ARROW_LINES',
        connectorStart: {endpointNodeID: guid(1), magnet: 'AUTO'}, connectorEnd: {endpointNodeID: guid(3), magnet: 'AUTO'},
        derivedImmutableFrameData: line(blobs, 'NONE', 'ARROW_LINES', [0, 0], [0, 180])}),
      // free ends.
      node(13, 'CONNECTOR', {x: 0, y: 600, w: 300, h: 0, strokePaints: [COLORS.black], strokeWeight: 2, connectorLineStyle: 'STRAIGHT', connectorEndCap: 'ARROW_LINES',
        connectorStart: {endpointNodeID: {sessionID: 4294967295, localID: 4294967295}, position: {x: 0, y: 600}}, connectorEnd: {endpointNodeID: {sessionID: 4294967295, localID: 4294967295}, position: {x: 300, y: 600}}}),
      // attached at a place on the shape.
      node(14, 'CONNECTOR', {x: 0, y: 0, w: 10, h: 10, strokePaints: [COLORS.violet], strokeWeight: 2, connectorLineStyle: 'STRAIGHT', connectorEndCap: 'ARROW_LINES',
        connectorStart: {endpointNodeID: guid(5), magnet: 'NONE', relativePosition: {x: 0.25, y: 0.75}}, connectorEnd: {endpointNodeID: guid(6), magnet: 'CENTER'}}),
      // curved, through the points of its line.
      node(15, 'CONNECTOR', {x: 1100, y: 0, w: 200, h: 300, strokePaints: [COLORS.orange], strokeWeight: 3, connectorLineStyle: 'CURVED', connectorStartCap: 'NONE', connectorEndCap: 'ARROW_LINES',
        connectorStart: {endpointNodeID: guid(5), magnet: 'AUTO'}, connectorEnd: {endpointNodeID: guid(6), magnet: 'AUTO'},
        derivedImmutableFrameData: line(blobs, 'NONE', 'ARROW_LINES', [0, 0], [200, 300], [[100, 0], [-100, 0]])}),
      // a connector to nothing that is there.
      node(16, 'CONNECTOR', {x: 0, y: 0, w: 10, h: 10, connectorLineStyle: 'STRAIGHT',
        connectorStart: {endpointNodeID: guid(1), magnet: 'LEFT'}, connectorEnd: {endpointNodeID: guid(99), magnet: 'LEFT'}})
    ];
    save('figma-connectors', nodes, nodes.map((_, i) => i + 1), '', {blobs});
  }
}
