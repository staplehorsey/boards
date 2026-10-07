// More FigJam clipboard fixtures (parity/fixtures/figma-*.clip.json), the kinds of node make-figma.mjs has not
// got: tables, code blocks, link and embed widgets, speech bubbles, pen and highlighter drawings, stamps and
// icons, mind maps. The schema is that of make-figma.mjs with the fields these need.
//   node parity/fixtures/make-figma-more.mjs
import fs from 'node:fs';
import path from 'node:path';
import {fileURLToPath} from 'node:url';
import {DEFS, figmaHtml, node, text, rich, guid, rgb, network, turned} from './make-figma.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));

// ---------------------------------------------------------------------------------------------- the schema
const enumOf = (name, ...names) => ({name, kind: 0, fields: names.map((n, i) => ({name: n, type: 'uint', array: false, id: i}))});
const defs = DEFS.map(d => ({...d, fields: d.fields.map(f => ({...f}))}));
const byName = n => defs.find(d => d.name === n);
const add = (typeName, ...fields) => {
  const d = byName(typeName);
  let id = Math.max(0, ...d.fields.map(f => f.id));
  for (const [name, type, array] of fields) d.fields.push({name, type, array: !!array, id: ++id});
};
const define = (d) => { defs.push(d); return d; };
const message = (name, ...fields) => define({name, kind: 2, fields: fields.map(([n, t, a], i) => ({name: n, type: t, array: !!a, id: i + 1}))});
const struct = (name, ...fields) => define({name, kind: 1, fields: fields.map(([n, t, a], i) => ({name: n, type: t, array: !!a, id: i + 1}))});
const replaceEnum = (name, ...names) => { defs[defs.findIndex(d => d.name === name)] = enumOf(name, ...names); };

replaceEnum('NodeType', 'NONE', 'DOCUMENT', 'CANVAS', 'GROUP', 'FRAME', 'SECTION', 'STICKY', 'SHAPE_WITH_TEXT', 'TEXT', 'CONNECTOR', 'TABLE', 'WIDGET', 'STAMP',
  'CODE_BLOCK', 'VECTOR', 'HIGHLIGHT', 'INSTANCE', 'SYMBOL');
replaceEnum('ShapeType', 'SQUARE', 'ELLIPSE', 'DIAMOND', 'TRIANGLE_UP', 'TRIANGLE_DOWN', 'ROUNDED_RECTANGLE', 'PARALLELOGRAM_RIGHT', 'PARALLELOGRAM_LEFT',
  'ENG_DATABASE', 'HEXAGON', 'STAR', 'TRAPEZOID', 'SPEECH_BUBBLE');
replaceEnum('PaintType', 'SOLID', 'IMAGE');
define(enumOf('StrokeCap', 'NONE', 'ROUND', 'SQUARE', 'ARROW_LINES', 'ARROW_EQUILATERAL', 'HIGHLIGHT'));
define(enumOf('StrokeJoin', 'MITER', 'BEVEL', 'ROUND'));
define(enumOf('StrokeAlign', 'CENTER', 'INSIDE', 'OUTSIDE'));
define(enumOf('BlendMode', 'NORMAL', 'LINEAR_BURN', 'MULTIPLY'));
define(enumOf('RuleType', 'NONE', 'TREE'));
define(enumOf('ConnectorType', 'STRAIGHT', 'DIAGRAM'));
struct('Image', ['hash', 'byte', true], ['name', 'string']);
message('TableEntry', ['id', 'GUID'], ['position', 'string'], ['size', 'float']);
message('TableMap', ['entries', 'TableEntry', true]);
message('WidgetMetadata', ['pluginID', 'string']);
message('LinkData', ['url', 'string'], ['title', 'string']);
message('VectorMore', ['normalizedSize', 'Vector']);
message('Symbol', ['symbolID', 'GUID'], ['symbolOverrides', 'Override', true]);
message('Property', ['property', 'string'], ['nodePaths', 'GuidPath', true]);
message('PlatformShape', ['behaviorType', 'string'], ['propertyMapEntries', 'Property', true], ['thumbnailNode', 'GuidPath']);
message('PositionRef', ['guid', 'GUID'], ['position', 'string']);

add('Paint', ['blendMode', 'BlendMode'], ['image', 'Image']);
add('Override', ['blendMode', 'BlendMode'], ['opacity', 'float']);
add('NodeChange',
  ['tableRowPositions', 'TableMap'], ['tableColumnPositions', 'TableMap'], ['tableColumnWidths', 'TableMap'],
  ['widgetMetadata', 'WidgetMetadata'], ['linkPreviewData', 'LinkData'], ['embedData', 'LinkData'],
  ['opacity', 'float'], ['strokeCap', 'StrokeCap'], ['strokeJoin', 'StrokeJoin'], ['strokeAlign', 'StrokeAlign'], ['blendMode', 'BlendMode'],
  ['vectorData', 'VectorData'], ['symbolData', 'Symbol'], ['overriddenSymbolID', 'GUID'], ['componentKey', 'string'],
  ['platformShapeDefinition', 'PlatformShape'],
  ['diagramLayoutRuleType', 'RuleType'], ['diagramParentIndex', 'PositionRef'], ['connectorType', 'ConnectorType']);
add('VectorData', ['normalizedSize', 'Vector']);

const opts = (extra = {}) => ({defs, ...extra});
function save(name, nodes, roots = nodes.map(n => n.guid.localID), plain = '', extra = {}) {
  const html = figmaHtml(nodes, roots.map(guid), opts(extra));
  fs.writeFileSync(path.join(here, `${name}.clip.json`), JSON.stringify({text: plain, html}, null, 1));
}

// ---------------------------------------------------------------------------------------------- helpers
const COLORS = {
  yellow: rgb(255, 201, 67), red: rgb(255, 133, 119), blue: rgb(61, 173, 255), green: rgb(102, 213, 117), grey: rgb(179, 179, 179),
  black: rgb(30, 30, 30), white: rgb(255, 255, 255), lightgrey: rgb(230, 230, 230), lightblue: rgb(194, 228, 255), violet: rgb(205, 180, 255)
};
const g = (n, s = 7) => ({sessionID: s, localID: n});
const path3 = (k, row, col) => ({guids: [{sessionID: 4e7, localID: k}, g(row, 9), g(col, 9)]});
const path1 = k => ({guids: [{sessionID: 4e7, localID: k}]});
const L = (lineType, indentationLevel = 0) => ({lineType, indentationLevel});

// A table of `rows` x `cols` cells: cells [[text | {text, fill, align, size}]]. Rows ids 100.., columns 200...
function table(n, cells, {x = 0, y = 0, widths, heights, parent = 0, base = {fontSize: 16}} = {}) {
  const rows = cells.length, cols = cells[0].length;
  const rowIds = cells.map((_, i) => 100 + i), colIds = cells[0].map((_, j) => 200 + j);
  const overrides = [{guidPath: path1(3), ...base}];
  cells.forEach((row, i) => row.forEach((c, j) => {
    const cell = typeof c === 'string' ? {text: c} : c;
    if (cell.text !== undefined) overrides.push({guidPath: path3(1, rowIds[i], colIds[j]),
      textData: rich([[cell.text, 0]]).textData, ...(cell.align ? {textAlignHorizontal: cell.align} : {}), ...(cell.size ? {fontSize: cell.size} : {})});
    if (cell.fill) overrides.push({guidPath: path3(0, rowIds[i], colIds[j]), fillPaints: [cell.fill]});
  }));
  const ws = widths || colIds.map(() => 120);
  return node(n, 'TABLE', {parent, x, y, w: ws.reduce((a, b) => a + b, 0), h: rows * 40, name: 'Table',
    tableRowPositions: {entries: rowIds.map((id, i) => ({id: g(id, 9), position: String.fromCharCode(33 + i)}))},
    tableColumnPositions: {entries: colIds.map((id, i) => ({id: g(id, 9), position: String.fromCharCode(33 + i)}))},
    tableColumnWidths: {entries: colIds.map((id, i) => ({id: g(id, 9), size: ws[i]}))},
    nodeGenerationData: {overrides}});
}

// ---------------------------------------------------------------------------------------------- the samples
const which = process.argv[2];
const want = name => !which || which === name;

if (want('figma-tables')) {
  const nodes = [
    table(1, [['Name', 'Qty', 'Price'], ['Apple', '3', {text: '1.20', align: 'RIGHT'}], ['Pear', {text: '10', fill: COLORS.lightblue}, '0.80']], {x: 0, y: 0, widths: [160, 80, 100]}),
    table(2, [['a', 'b'], ['c', 'd']], {x: 600, y: 0, widths: [30, 400], base: {fontSize: 24}}),
    table(3, [[{text: 'Big', size: 32}, {text: 'filled', fill: COLORS.yellow}]], {x: 0, y: 300}),
    table(4, [['one']], {x: 600, y: 300, widths: [200]}),
    table(5, [['one', {}], [{}, 'two\nlines'], [{text: 'mid', align: 'CENTER', fill: COLORS.red}, {text: 'r', fill: COLORS.white}]], {x: 0, y: 600, widths: [100, 150]})
  ];
  save('figma-tables', nodes, nodes.map((_, i) => i + 1));
}

const body = (chars, lang) => ({codeBlockLanguage: lang, nodeGenerationData: {overrides: [{guidPath: path1(1), textData: rich([[chars, 0]]).textData}]}});
const code = (n, o) => node(n, 'CODE_BLOCK', {w: 400, h: 120, ...o});
const widget = (n, plugin, key, url, title, o = {}) => node(n, 'WIDGET', {w: 300, h: 160, widgetMetadata: {pluginID: plugin}, [key]: {url, title}, ...o});

if (want('figma-code')) {
  const nodes = [
    code(1, {x: 0, y: 0, ...body('const a = 1;\nconsole.log(a);', 'JAVASCRIPT')}),
    code(2, {x: 500, y: 0, ...body('just words\nand more', 'PLAINTEXT')}),
    code(3, {x: 0, y: 200, ...body('mystery', 'NOPE')}),
    code(4, {x: 500, y: 200, ...body('', 'PYTHON')})
  ];
  save('figma-code', nodes, nodes.map((_, i) => i + 1));
}

if (want('figma-widgets')) {
  const nodes = [
    widget(5, 'LINK_PREVIEW_WIDGET', 'linkPreviewData', 'https://example.com/a', 'Example', {x: 0, y: 0}),
    widget(6, 'EMBED_WIDGET', 'embedData', 'https://example.com/b%20c', '', {x: 400, y: 0}),
    widget(7, 'LINK_PREVIEW_WIDGET', 'linkPreviewData', 'ftp://nope', 'Not http', {x: 0, y: 300}),
    widget(8, 'OTHER_WIDGET', 'linkPreviewData', 'https://example.com/x', 'x', {x: 400, y: 300}),
    node(9, 'STICKY', {x: 800, y: 0, w: 240, h: 240, fillPaints: [COLORS.yellow], ...text('beside', {fontSize: 20})})
  ];
  save('figma-widgets', nodes);
}

if (want('tmp-one')) {
  const nodes = [node(9, 'SHAPE_WITH_TEXT', {x: 0, y: 0, w: 240, h: 140, shapeWithTextType: 'SPEECH_BUBBLE', fillPaints: [COLORS.yellow], strokePaints: [COLORS.black], strokeWeight: 2, ...text('Hello', {fontSize: 20})})];
  save('tmp-one', nodes);
}

if (want('figma-bubbles')) {
  const nodes = [
    node(9, 'SHAPE_WITH_TEXT', {x: 0, y: 0, w: 240, h: 140, shapeWithTextType: 'SPEECH_BUBBLE', fillPaints: [COLORS.yellow], strokePaints: [COLORS.black], strokeWeight: 2, ...text('Hello', {fontSize: 20})}),
    node(10, 'SHAPE_WITH_TEXT', {x: 400, y: 0, w: 200, h: 100, shapeWithTextType: 'SPEECH_BUBBLE', fillPaints: [], strokePaints: [COLORS.blue], strokeWeight: 2, dashPattern: [6, 4], ...text('Dashed', {fontSize: 16})}),
    node(11, 'SHAPE_WITH_TEXT', {...turned(300, 300, 200, 100, 90), shapeWithTextType: 'SPEECH_BUBBLE', fillPaints: [COLORS.blue], strokePaints: [], strokeWeight: 0, ...text('Turned', {fontSize: 16})})
  ];
  save('figma-bubbles', nodes);
}

if (want('figma-drawings')) {
  const blobs = [];
  const drawn = (n, type, w, h, vertices, edges, o = {}) => {
    blobs.push(network(vertices, edges));
    return node(n, type, {w, h, strokePaints: [COLORS.black], strokeWeight: 4, strokeCap: 'ROUND', strokeJoin: 'ROUND',
      vectorData: {vectorNetworkBlob: blobs.length - 1, normalizedSize: {x: w, y: h}}, ...o});
  };
  const v = (x, y, style = 0) => ({style, x, y});
  const e = (a, b, extra = {}) => ({style: 0, a, b, ...extra});
  const nodes = [
    // a thin pen line of three points, the middle one with handles
    drawn(1, 'VECTOR', 200, 80, [v(0, 80), v(100, 0), v(200, 80)], [e(0, 1, {out: [20, 0], in: [-30, 0]}), e(1, 2, {out: [30, 0], in: [-20, 0]})], {x: 0, y: 0, strokePaints: [COLORS.red]}),
    // a thick one
    drawn(2, 'VECTOR', 160, 60, [v(0, 0), v(160, 60)], [e(0, 1)], {x: 300, y: 0, strokeWeight: 12, strokePaints: [COLORS.blue]}),
    // a highlighter
    drawn(3, 'HIGHLIGHT', 240, 40, [v(0, 20), v(120, 0), v(240, 20)], [e(0, 1), e(1, 2)], {x: 0, y: 200, strokeWeight: 24, strokeCap: 'HIGHLIGHT', strokePaints: [rgb(255, 235, 59)]}),
    // scaled: the network is of a 100 x 50 box drawn in 200 x 100
    drawn(4, 'VECTOR', 200, 100, [v(0, 0), v(100, 50), v(50, 50)], [e(0, 1), e(1, 2)], {x: 400, y: 200, vectorData: {vectorNetworkBlob: blobs.length, normalizedSize: {x: 100, y: 50}}}),
    // turned 30 degrees
    drawn(5, 'VECTOR', 150, 150, [v(0, 0), v(150, 150)], [e(0, 1)], {...turned(300, 500, 150, 150, 30), strokePaints: [COLORS.green]}),
    // the vertices in another order than the edges say
    drawn(6, 'VECTOR', 100, 100, [v(100, 100), v(0, 0), v(50, 50)], [e(1, 2), e(2, 0)], {x: 600, y: 400}),
    // not drawn as the pen does: a dashed line, a filled shape, a loop, one with a flat cap
    drawn(7, 'VECTOR', 100, 100, [v(0, 0), v(100, 100)], [e(0, 1)], {x: 0, y: 700, dashPattern: [4, 4]}),
    drawn(8, 'VECTOR', 100, 100, [v(0, 0), v(100, 100)], [e(0, 1)], {x: 200, y: 700, fillPaints: [COLORS.yellow]}),
    drawn(9, 'VECTOR', 100, 100, [v(0, 0), v(100, 0), v(100, 100)], [e(0, 1), e(1, 2), e(2, 0)], {x: 400, y: 700}),
    drawn(10, 'VECTOR', 100, 100, [v(0, 0), v(100, 100)], [e(0, 1)], {x: 600, y: 700, strokeCap: 'SQUARE'}),
    drawn(11, 'VECTOR', 100, 100, [v(0, 0), v(100, 100)], [e(0, 1)], {x: 800, y: 700, strokePaints: [rgb(30, 30, 30), rgb(255, 0, 0)]})
  ];
  nodes[3].vectorData.vectorNetworkBlob = 3;
  save('figma-drawings', nodes, undefined, '', {blobs});
}

// ---------------------------------------------------------------------------------------------- stamps and icons
const hashOf = hex => ({type: 'IMAGE', opacity: 1, visible: true, image: {hash: Array.from(Buffer.from(hex, 'hex')), name: 'stamp'}});
const gp = (...ns) => ({guids: ns.map(n => g(n, 7))});

if (want('figma-stamps')) {
  const stamp = (n, x, y, hex, o = {}) => node(n, 'STAMP', {x, y, w: 100, h: 100, fillPaints: [hashOf(hex)], name: 'stamp', ...o});
  const nodes = [
    stamp(1, 0, 0, '933574dba7004721d4f0fe0ba0f4d5069e106383'),
    stamp(2, 200, 0, 'f54909c2377f2c9da84382594e98db7b2a5c5f8f'),
    stamp(3, 400, 0, '3b83c9551d5d60e27ad4ca2f67cd10358a154401'),
    stamp(4, 600, 0, 'aa22611268cdcc5c6a89b0fbfdb1acbf6d98378d'),
    stamp(5, 800, 0, 'dc3494ceba62ff9ff7e2eda64109f63958b2ddd8'),
    stamp(6, 0, 200, 'af824a5efc8f5738e597b114e77ec693dc694783'),
    stamp(7, 200, 200, 'c32fac5da104a7d1360acecfcf92d4df9cb5e51c'),
    // an emoji (the stamp's name), the same not named an emoji, one nobody knows, one hidden
    stamp(8, 400, 200, '0000000000000000000000000000000000000001', {name: '\u{1F600}'}),
    stamp(9, 600, 200, '0000000000000000000000000000000000000002', {name: 'nope'}),
    stamp(10, 800, 200, '0000000000000000000000000000000000000003'),
    stamp(11, 0, 400, '933574dba7004721d4f0fe0ba0f4d5069e106383', {visible: false}),
    stamp(12, 200, 400, '933574dba7004721d4f0fe0ba0f4d5069e106383', {w: 60, h: 60}),
    // the eyeballs component
    node(20, 'SYMBOL', {x: 3000, y: 0, w: 100, h: 100, componentKey: 'a92be0f6fbcdf92bddba290378e7ee12fda5a008'}),
    node(21, 'INSTANCE', {x: 400, y: 400, w: 120, h: 120, symbolData: {symbolID: g(20, 7)}})
  ];
  save('figma-stamps', nodes, [1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 21]);
}

if (want('figma-components')) {
  const box = 'b2dfdd2e8e37d5b5b47129a5bf7585f5276d1640';
  const nodes = [
    // a database component whose fill and text the instance overrides
    node(30, 'SYMBOL', {x: 3000, y: 0, w: 100, h: 100, componentKey: '5ce69e71c8b11da1ea15262f0209705eb0246315',
      platformShapeDefinition: {behaviorType: 'SHAPE', propertyMapEntries: [{property: 'FILL', nodePaths: [gp(31)]}, {property: 'TEXT', nodePaths: [gp(32)]}, {property: 'STROKE_COLOR', nodePaths: [gp(33)]}]}}),
    node(31, 'SHAPE_WITH_TEXT', {parent: 30, x: 0, y: 0, w: 100, h: 100, shapeWithTextType: 'SQUARE', fillPaints: [COLORS.green]}),
    node(32, 'TEXT', {parent: 30, x: 0, y: 100, w: 100, h: 20, ...text('Database', {fontSize: 16})}),
    node(33, 'SHAPE_WITH_TEXT', {parent: 30, x: 0, y: 0, w: 10, h: 10, shapeWithTextType: 'SQUARE', strokePaints: [COLORS.red], strokeWeight: 3}),
    node(40, 'INSTANCE', {x: 0, y: 0, w: 120, h: 120, symbolData: {symbolID: g(30, 7), symbolOverrides: [
      {guidPath: gp(31), fillPaints: [COLORS.blue]},
      {guidPath: gp(32), textData: rich([['Main DB', 0]]).textData}]}}),
    // the same with nothing overridden
    node(41, 'INSTANCE', {x: 300, y: 0, w: 120, h: 120, symbolData: {symbolID: g(30, 7)}}),
    // a shape component that is none of the known ones
    node(50, 'SYMBOL', {x: 3000, y: 300, w: 100, h: 100, componentKey: 'ffffffffffffffffffffffffffffffffffffffff',
      platformShapeDefinition: {behaviorType: 'SHAPE', propertyMapEntries: [{property: 'TEXT', nodePaths: [gp(51)]}]}}),
    node(51, 'TEXT', {parent: 50, x: 0, y: 0, w: 100, h: 20, ...text('Thing', {fontSize: 16})}),
    node(52, 'INSTANCE', {x: 600, y: 0, w: 120, h: 120, symbolData: {symbolID: g(50, 7)}}),
    // a component that is not a shape
    node(60, 'SYMBOL', {x: 3000, y: 600, w: 100, h: 100, componentKey: box}),
    node(61, 'INSTANCE', {x: 900, y: 0, w: 120, h: 120, symbolData: {symbolID: g(60, 7)}})
  ];
  save('figma-components', nodes, [40, 41, 52, 61]);
}

if (want('figma-mindmap')) {
  const leaf = (n, parent, pos, x, y, chars, o = {}) => node(n, 'TEXT', {x, y, w: 160, h: 40, fontSize: 20, textAutoResize: 'WIDTH_AND_HEIGHT',
    diagramLayoutRuleType: 'TREE', diagramParentIndex: {guid: g(parent, 7), position: pos}, ...text(chars, {fontSize: 20}), ...o});
  const line = (n, from, to, o = {}) => node(n, 'CONNECTOR', {x: 0, y: 0, w: 10, h: 10, connectorType: 'DIAGRAM', connectorLineStyle: 'ELBOWED', strokePaints: [COLORS.black], strokeWeight: 2,
    connectorStart: {endpointNodeID: g(from, 7), magnet: 'RIGHT'}, connectorEnd: {endpointNodeID: g(to, 7), magnet: 'LEFT'}, ...o});
  const nodes = [
    node(1, 'TEXT', {x: 400, y: 300, w: 160, h: 40, fontSize: 28, textAutoResize: 'WIDTH_AND_HEIGHT', diagramLayoutRuleType: 'TREE', ...text('Root', {fontSize: 28})}),
    leaf(2, 1, '"', 700, 200, 'Right one'),
    leaf(3, 1, '#', 700, 400, 'Right two'),
    leaf(4, 1, '!', 100, 300, 'Left one'),
    leaf(5, 2, '!', 1000, 150, 'Deeper'),
    leaf(6, 5, '!', 1300, 150, 'Deepest'),
    line(7, 1, 2), line(8, 1, 3), line(9, 1, 4), line(10, 2, 5),
    line(11, 5, 6, {...text('labelled', {fontSize: 16})}),
    // a text that is not in the tree, a sticky, and a tree that has a node of another kind in it
    node(12, 'TEXT', {x: 0, y: 700, w: 160, h: 40, fontSize: 20, textAutoResize: 'WIDTH_AND_HEIGHT', ...text('Plain', {fontSize: 20})}),
    node(13, 'STICKY', {x: 400, y: 700, w: 160, h: 160, fillPaints: [COLORS.yellow], ...text('Note', {fontSize: 18})}),
    node(14, 'TEXT', {x: 800, y: 700, w: 160, h: 40, fontSize: 20, textAutoResize: 'WIDTH_AND_HEIGHT', diagramLayoutRuleType: 'TREE', ...text('Lonely root', {fontSize: 20})}),
    leaf(15, 14, '!', 1100, 700, 'Its child'),
    leaf(16, 13, '!', 1100, 900, 'Child of a sticky')
  ];
  save('figma-mindmap', nodes);
}
