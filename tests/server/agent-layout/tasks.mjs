// The diagram tasks of the agent layout evaluation, each as an agent would
// carry it out through the MCP tools, on a board of its own:
//
// - `naive`: objects placed by hand with add_objects, as a model writes them
//   without measuring anything (its own guesses of sizes and spacing; long
//   texts in default-sized shapes, stickies 220 apart, labels on every link).
//   The same calls before and after: what changes is what the server and the
//   client make of them.
// - `tools`: the diagram tools (flowchart_create, mindmap_create,
//   sequence_diagram_create) and, where the server has them, the layout tools
//   and options (layout_objects, the layout report), used as their
//   descriptions say.
//
// Each task answers nothing; the board is scored afterwards.

export const ARCH_NODES = [
  ['web', 'Web client (ClojureScript, canvas renderer)'],
  ['api', 'HTTP API (axum handlers, auth middleware)'],
  ['ws', 'Live sync hub (websocket rooms, fan-out)'],
  ['mcp', 'MCP server (agent tools)'],
  ['items', 'Item store (items.rs, commit, diff)'],
  ['ai', 'AI chat (provider, credits)'],
  ['db', 'Postgres (items, stags, accounts)'],
  ['assets', 'Asset storage (disk or S3)'],
];
export const ARCH_EDGES = [
  ['web', 'api', 'HTTPS / JSON'], ['web', 'ws', 'websocket frames'], ['mcp', 'items', 'add_objects writes'],
  ['api', 'items', 'reads and writes'], ['ws', 'items', 'commits'], ['ai', 'mcp', 'same tools'],
  ['items', 'db', 'SQL (sqlx)'], ['api', 'assets', 'uploads'], ['web', 'assets', 'image downloads'], ['api', 'ai', 'chat turns'],
];
export const PIPE_NODES = [
  ['in', 'pill', 'Write received over the socket'],
  ['auth', 'diamond', 'Is the session token valid and not expired?'],
  ['access', 'diamond', 'Does the user have edit access to this board?'],
  ['stale', 'diamond', 'Is the write based on the latest stag?'],
  ['apply', 'rect', 'Apply the write and bump the stag'],
  ['fan', 'rect', 'Fan out to every subscriber in the room'],
  ['r401', 'rect', 'Reject with 401 and close the socket'],
  ['r403', 'rect', 'Reject with 403 Forbidden'],
  ['merge', 'rect', 'Merge with the newer version and retry'],
];
export const PIPE_EDGES = [
  ['in', 'auth', ''], ['auth', 'access', 'yes'], ['auth', 'r401', 'no'], ['access', 'stale', 'yes'], ['access', 'r403', 'no'],
  ['stale', 'apply', 'yes'], ['stale', 'merge', 'no'], ['merge', 'apply', 'retry'], ['apply', 'fan', ''],
];
export const PACKAGES = {
  'server/src': {
    'Boards & items': ['items.rs', 'commit.rs', 'diff.rs', 'transit.rs'],
    'Live sync': ['ws.rs', 'hub.rs', 'presence.rs'],
    'Agents': ['mcp.rs', 'agent.rs', 'agent_more.rs', 'agent_mermaid.rs', 'agent_sequence.rs'],
    'AI chat': ['ai_chat.rs', 'ai_provider.rs', 'ai_credits.rs'],
    'Accounts & auth': ['auth.rs', 'oauth.rs', 'sso.rs', 'accounts.rs'],
    'Workspaces & sharing': ['workspaces.rs', 'sharing.rs', 'teams.rs'],
    'Billing': ['billing.rs', 'billing_plans.rs', 'usage.rs'],
    'Files & export': ['assets.rs', 'storage.rs', 'portability.rs'],
  },
};
export const STICKY_ROWS = [
  ['Backlog: what people reported as broken this week', ['Connector labels overlap', 'Diamond text overflows', 'Arrows cross shapes', 'Section titles too long', 'Mind map crowded']],
  ['In progress: being fixed by the platform team', ['Measure text on the server', 'Relayout on load', 'Overlap report', 'Layered layout']],
  ['Done: shipped in the last release', ['Mermaid flowcharts', 'Sequence diagrams', 'Mind maps from outlines', 'Comments over MCP', 'Templates']],
];
export const SEQUENCE = {
  participants: ['Agent', 'MCP server', 'Item store', 'Browser'],
  events: [
    ['Agent', 'MCP server', 'tools/call add_objects'], ['MCP server', 'Item store', 'write items'],
    ['Item store', 'Browser', 'items frame (live sync)'], ['Browser', 'Browser', 'render, lay out'],
    ['Browser', 'Item store', 'write back measured geometry'], ['MCP server', 'Agent', 'ids, boxes, overlap report'],
  ],
};

// ---------------------------------------------------------------------------
// Naive: placed by hand.

export const naive = {
  async architecture(mcp, board) {
    const objects = [{type: 'section', ref: 'sec', x: -40, y: -80, width: 1000, height: 560,
      text: 'Architecture: how a request flows from the browser through the API and the sync hub to storage'}];
    ARCH_NODES.forEach(([ref, text], i) => objects.push({type: 'shape', shape: 'rect', ref, text, parent: 'sec', x: (i % 4) * 240, y: Math.floor(i / 4) * 220}));
    for (const [from, to, text] of ARCH_EDGES) objects.push({type: 'connector', from, to, text});
    return mcp('add_objects', {board_id: board, objects});
  },
  async pipeline(mcp, board) {
    const objects = [{type: 'text', x: 0, y: -90, text: 'Decision pipeline: what the server does with each write that comes in over the socket'}];
    const at = {in: [0, 0], auth: [240, 0], access: [480, 0], stale: [720, 0], apply: [960, 0], fan: [1200, 0], r401: [240, 200], r403: [480, 200], merge: [720, 200]};
    for (const [ref, shape, text] of PIPE_NODES) objects.push({type: 'shape', shape, ref, text, x: at[ref][0], y: at[ref][1]});
    for (const [from, to, text] of PIPE_EDGES) objects.push({type: 'connector', from, to, ...(text ? {text} : {})});
    return mcp('add_objects', {board_id: board, objects});
  },
  async mindmap(mcp, board) {
    const [root, branches] = Object.entries(PACKAGES)[0];
    await mcp('add_objects', {board_id: board, objects: [{type: 'mindmap', x: 0, y: 0, text: root,
      children: Object.entries(branches).map(([text, files]) => ({text, children: files.map(f => ({text: f}))}))}]});
  },
  async stickies(mcp, board) {
    const objects = [{type: 'section', ref: 'sec', x: -40, y: -60, width: 1000, height: 820, text: 'Polish board: agent-made diagrams, what is broken, in progress and done'}];
    STICKY_ROWS.forEach(([label, notes], r) => {
      objects.push({type: 'text', text: label, x: 0, y: r * 260, parent: 'sec'});
      objects[objects.length - 1].ref = `label${r}`;
      notes.forEach((text, i) => objects.push({type: 'sticky', text, ref: `s${r}-${i}`, x: i * 220, y: r * 260 + 30, parent: 'sec',
        color: ['yellow', 'blue', 'green'][r]}));
    });
    return mcp('add_objects', {board_id: board, objects});
  },
  async sequence(mcp, board) {
    await mcp('add_objects', {board_id: board, objects: [{type: 'sequence_diagram', x: 0, y: 0, participants: SEQUENCE.participants,
      events: SEQUENCE.events.map(([from, to, text]) => ({from, to, text}))}]});
  },
};

// ---------------------------------------------------------------------------
// Naive, then fixed from the layout report: the same calls, then what an
// agent does when add_objects answers problems (where the server has the
// report): lays the objects out (layout_objects), as the instructions say.

export const fix = Object.fromEntries(Object.entries(naive).map(([task, run]) => [task, async (mcp, board, has) => {
  const made = await run(mcp, board, has);
  const report = made?.layout_report;
  if (!has.report || !report || report.ok) return;
  if (task === 'stickies') {
    await mcp('layout_objects', {board_id: board, mode: 'rows', within: made.refs.sec,
      rows: STICKY_ROWS.map(([, notes], r) => [made.refs[`label${r}`], ...notes.map((_, i) => made.refs[`s${r}-${i}`])])});
  } else {
    await mcp('layout_objects', {board_id: board, mode: 'tidy'});
  }
}]));

// ---------------------------------------------------------------------------
// With the diagram tools, and the layout tools where the server has them.

const mermaidId = s => s.replace(/\W/g, '_');
const flowchart = (dir, nodes, edges, shapeOf) => [`graph ${dir}`,
  ...nodes.map(n => `  ${mermaidId(n[0])}${shapeOf(n)}`),
  ...edges.map(([a, b, t]) => `  ${mermaidId(a)} -->${t ? `|${t}|` : ''} ${mermaidId(b)}`)].join('\n');
const bracket = (shape, text) => ({rect: `["${text}"]`, diamond: `{"${text}"}`, pill: `(["${text}"])`}[shape]);

export const tools = {
  async architecture(mcp, board, has) {
    await mcp('flowchart_create', {board_id: board, x: 0, y: 0,
      mermaid: flowchart('TD', ARCH_NODES, ARCH_EDGES, n => bracket('rect', n[1]))});
    if (has.report) await fixFromReport(mcp, board);
  },
  async pipeline(mcp, board, has) {
    await mcp('flowchart_create', {board_id: board, x: 0, y: 0,
      mermaid: flowchart('LR', PIPE_NODES, PIPE_EDGES, n => bracket(n[1], n[2]))});
    if (has.report) await fixFromReport(mcp, board);
  },
  async mindmap(mcp, board) {
    const [root, branches] = Object.entries(PACKAGES)[0];
    const text = [root, ...Object.entries(branches).flatMap(([b, files]) => [`  ${b}`, ...files.map(f => `    ${f}`)])].join('\n');
    await mcp('mindmap_create', {board_id: board, x: 0, y: 0, text});
  },
  async stickies(mcp, board, has) {
    if (!has.layout) return naive.stickies(mcp, board);
    // A section, a label and a row of stickies per group, each row laid out in a grid inside the section.
    const objects = [{type: 'section', ref: 'sec', x: 0, y: 0, text: 'Polish board: agent-made diagrams, what is broken, in progress and done'}];
    STICKY_ROWS.forEach(([label, notes], r) => {
      objects.push({type: 'text', text: label, ref: `label${r}`, parent: 'sec'});
      notes.forEach((text, i) => objects.push({type: 'sticky', text, ref: `s${r}-${i}`, parent: 'sec', color: ['yellow', 'blue', 'green'][r]}));
    });
    const made = await mcp('add_objects', {board_id: board, objects});
    const ids = made.refs;
    await mcp('layout_objects', {board_id: board, mode: 'rows', within: ids.sec,
      rows: STICKY_ROWS.map(([, notes], r) => [ids[`label${r}`], ...notes.map((_, i) => ids[`s${r}-${i}`])])});
    if (has.report) await fixFromReport(mcp, board);
  },
  async sequence(mcp, board) {
    const alias = new Map(SEQUENCE.participants.map((p, i) => [p, `P${i}`]));
    await mcp('sequence_diagram_create', {board_id: board, x: 0, y: 0, mermaid: ['sequenceDiagram',
      ...SEQUENCE.participants.map(p => `  participant ${alias.get(p)} as ${p}`),
      ...SEQUENCE.events.map(([a, b, t]) => `  ${alias.get(a)}->>${alias.get(b)}: ${t}`)].join('\n')});
  },
};

// What an agent does with the layout report get_board answers: when it lists
// problems, it lays the objects out again (layout_objects tidy) once.
async function fixFromReport(mcp, board) {
  const b = await mcp('get_board', {board_id: board});
  const r = b.layout_report;
  if (r && (r.overlaps?.length || r.connectors_through_objects?.length || r.label_collisions?.length)) {
    await mcp('layout_objects', {board_id: board, mode: 'tidy', ids: b.objects.map(o => o.id)});
  }
}

export const TASKS = ['architecture', 'pipeline', 'mindmap', 'stickies', 'sequence'];
