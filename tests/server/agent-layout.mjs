// What an agent makes through MCP is drawn as the client draws what it makes
// itself, as soon as the board loads, without anyone touching it: every kind
// of object is settled (rendering it again, as a touch does, changes no rect,
// text rect, connector line or label box: board.state.geometry/unsettled), the
// server keeps what was drawn (written back once), and what the server told
// the agent before any browser drew it is where it is drawn. Also with the
// board open while the agent writes, and after it changes text. And the
// layout tools leave nothing on top of anything (agent-layout/metrics.mjs).
//
//   BOARDS_URL=http://localhost:8912 node tests/server/agent-layout.mjs
import {BASE, api, assert, login, run, step, waitFor} from './lib.mjs';
import {score, storedMismatch} from './agent-layout/metrics.mjs';

const settled = page => waitFor(() => page.evaluate(() => {
  const g = window.__boards.geometry();
  return g.length > 0 && g.every(o => o.rendered) && !window.__boards.saving();
}), {timeout: 20000, message: 'the board drawn and written'});

await run('agent layout', async browser => {
  const {page} = await login(browser, 'Layouts');
  const errors = [];
  page.on('pageerror', e => errors.push(e.message));
  const workspace = await page.evaluate(() => window.__boards.workspaceId());
  const {token} = await api(page, 'account.create-api-token', {name: 'layout'});
  let id = 0;
  const mcp = async (name, args) => {
    const r = (await (await fetch(`${BASE}/mcp`, {method: 'POST', headers: {'content-type': 'application/json', authorization: `Bearer ${token}`},
      body: JSON.stringify({jsonrpc: '2.0', id: ++id, method: 'tools/call', params: {name, arguments: args}})})).json()).result;
    assert.ok(!r.isError, `${name}: ${r.content?.[0]?.text}`);
    return r.structuredContent;
  };
  const open = async board => {
    await page.goto(`${BASE}/?item=${board}`);
    await page.waitForFunction(() => window.__boards?.connected(), null, {timeout: 20000});
    await settled(page);
  };
  const unsettled = () => page.evaluate(() => window.__boards.unsettled());
  const geometry = () => page.evaluate(() => window.__boards.geometry());

  await step('every kind of object an agent makes is settled on load, as drawn here, and kept as drawn', async () => {
    const board = (await mcp('create_board', {workspace_id: workspace, title: 'Kinds'})).id;
    const made = await mcp('add_objects', {board_id: board, objects: [
      {type: 'sticky', text: 'A sticky with a few words on it', x: 0, y: 0},
      {type: 'shape', ref: 'a', text: 'A rect with a long text that wraps over several lines', x: 300, y: 0},
      {type: 'shape', ref: 'd', shape: 'diamond', text: 'Is the session token valid and not expired?', x: 300, y: 300},
      {type: 'shape', ref: 'e', shape: 'ellipse', text: 'An ellipse', x: 700, y: 0},
      {type: 'shape', ref: 'p', shape: 'pill', text: 'Done', x: 700, y: 300},
      {type: 'connector', from: 'a', to: 'd', text: 'checks'},
      {type: 'connector', from: 'd', to: 'p', text: 'yes'},
      {type: 'connector', from: 'a', to: 'e', connector_type: 'straight', text: 'also'},
      {type: 'text', text: 'A heading of a few words', x: 0, y: 320},
      {type: 'section', ref: 's', text: 'A section titled at some length', x: 1000, y: 0, width: 600, height: 400},
      {type: 'sticky', text: 'In the section', x: 1040, y: 60, parent: 's'},
      {type: 'frame', frame_type: 'plain', text: 'Frame', x: 1000, y: 500, width: 400, height: 300},
      {type: 'mindmap', x: 0, y: 700, text: 'Root', children: [{text: 'One branch', children: [{text: 'leaf'}, {text: 'another leaf'}]}, {text: 'Two'}]},
      {type: 'link', url: 'https://example.com', title: 'Example', enrich: false, x: 0, y: 500},
      {type: 'stack', x: 1700, y: 0, title: 'Stack', cards: ['First card', 'Second card']},
      {type: 'card', title: 'A card alone', x: 1700, y: 700},
      {type: 'freehand', points: [[0, 1100], [50, 1150], [100, 1100]]},
      {type: 'wireframe', element: 'button', text: 'Press', x: 400, y: 1100},
      {type: 'wireframe', element: 'input', text: 'Name', x: 600, y: 1100},
      {type: 'sequence_diagram', x: 800, y: 1100, participants: ['A', 'B'], events: [{from: 'A', to: 'B', text: 'hi'}]},
    ]});
    assert.ok(made.objects.every(o => o.box), 'each object answered with its box');
    const estimated = (await mcp('get_board', {board_id: board})).objects;
    await open(board);
    assert.deepEqual(await unsettled(), [], 'a touch changes nothing');
    const drawn = await geometry();
    // The diamond grew to its text, its text within its outline.
    const diamond = drawn.find(o => o.shape === 'diamond');
    assert.equal(score(drawn).counts.textOverflow, 0, JSON.stringify(diamond));
    // Written back: the server has what was drawn.
    await waitFor(async () => storedMismatch((await mcp('get_board', {board_id: board})).objects, drawn).length === 0,
      {message: 'the drawn geometry written back'});
    // What the agent was told before the board was drawn: where it is drawn (shapes, stickies, texts, mind maps).
    const kinds = new Set(['shape', 'sticky', 'text', 'mindmap', 'mindmap_node', 'section', 'frame']);
    const measured = estimated.filter(o => kinds.has(o.type));
    assert.ok(measured.length >= 12, `${measured.length} measured`);
    const off = storedMismatch(measured, drawn);
    assert.deepEqual(off, [], 'the server measured them as drawn');
    assert.deepEqual(errors, []);
  });

  await step('with the board open while the agent writes, and changes text: settled, and written back', async () => {
    const board = (await mcp('create_board', {workspace_id: workspace, title: 'Live'})).id;
    await mcp('add_objects', {board_id: board, objects: [{type: 'sticky', text: 'here first', x: -400, y: 0}]});
    await open(board);
    const made = await mcp('add_objects', {board_id: board, objects: [
      {type: 'shape', ref: 'a', text: 'Start', x: 0, y: 0},
      {type: 'shape', ref: 'b', shape: 'diamond', text: 'Ok?', x: 0, y: 300},
      {type: 'connector', ref: 'c', from: 'a', to: 'b', text: 'next'},
    ]});
    await waitFor(async () => (await geometry()).length === 4 && (await geometry()).every(o => o.rendered), {message: 'drawn live'});
    await settled(page);
    assert.deepEqual(await unsettled(), []);
    // Its text grows the diamond: the connector at it follows, without a touch.
    await mcp('update_objects', {board_id: board, objects: [{id: made.refs.b, text: 'Is the write based on the latest stag of the board, or an older one?'}]});
    await waitFor(async () => (await geometry()).find(o => o.id === made.refs.b)?.rect.height > 144, {message: 'the diamond grown'});
    await settled(page);
    assert.deepEqual(await unsettled(), [], 'the connector at the grown diamond follows it');
    const drawn = await geometry();
    await waitFor(async () => storedMismatch((await mcp('get_board', {board_id: board})).objects, drawn).length === 0,
      {message: 'written back by the open client'});
  });

  await step('an agent laying out what it just made, while this client writes its drawing back: the layout wins, drawn', async () => {
    const board = (await mcp('create_board', {workspace_id: workspace, title: 'Race'})).id;
    await mcp('add_objects', {board_id: board, objects: [{type: 'sticky', text: 'here first', x: -600, y: 0}]});
    await open(board);
    // Made and laid out at once: this client's write-back of the first drawing meets the layout.
    const made = await mcp('add_objects', {board_id: board, objects: [
      {type: 'shape', ref: 'a', text: 'One', x: 0, y: 0}, {type: 'shape', ref: 'b', text: 'Two', x: 0, y: 0},
      {type: 'shape', ref: 'c', text: 'Three', x: 0, y: 0},
      {type: 'connector', from: 'a', to: 'b', text: 'first'}, {type: 'connector', from: 'a', to: 'c', text: 'second'}]});
    const laid = await mcp('layout_objects', {board_id: board, mode: 'graph', ids: ['a', 'b', 'c'].map(r => made.refs[r])});
    assert.equal(laid.layout_report.ok, true, JSON.stringify(laid.layout_report));
    const want = Object.fromEntries(laid.objects.map(o => [o.id, o.box]));
    await waitFor(async () => {
      const g = await geometry();
      return ['a', 'b', 'c'].every(r => {
        const o = g.find(x => x.id === made.refs[r]);
        return o?.rendered && Math.abs(o.rect.x - want[o.id].x) < 1 && Math.abs(o.rect.y - want[o.id].y) < 1;
      });
    }, {message: 'drawn where laid out'});
    await settled(page);
    assert.deepEqual(await unsettled(), []);
    const drawn = await geometry();
    assert.equal(score(drawn).counts.overlaps, 0);
    assert.equal(score(drawn).counts.edgeThroughNodes, 0);
    await waitFor(async () => storedMismatch((await mcp('get_board', {board_id: board})).objects, drawn).length === 0,
      {message: 'the server has it as drawn'});
  });

  await step('two people with the board open while the agent writes: both draw it alike, and it is kept so', async () => {
    const board = (await mcp('create_board', {workspace_id: workspace, title: 'Two'})).id;
    await mcp('add_objects', {board_id: board, objects: [{type: 'sticky', text: 'here first', x: -400, y: 0}]});
    await open(board);
    const other = await browser.newPage({viewport: {width: 1300, height: 860}});
    // The same person in a second window (another connection on the board).
    await other.context().addCookies(await page.context().cookies());
    await other.goto(`${BASE}/?item=${board}`);
    await other.waitForFunction(() => window.__boards?.connected(), null, {timeout: 20000});
    await settled(other);
    await mcp('flowchart_create', {board_id: board, x: 0, y: 0, mermaid: 'graph TD\n  A[Start here] -->|go| B{Is it a long question to ask?}\n  B -->|yes| C[Done]\n  B -->|no| A'});
    const count = p => p.evaluate(() => window.__boards.geometry().length);
    await waitFor(async () => (await count(page)) === 7 && (await count(other)) === 7, {message: 'both drawn'});
    await settled(page);
    await settled(other);
    const strip = g => JSON.stringify(g.map(({rendered, ...o}) => o).sort((a, b) => a.id.localeCompare(b.id)));
    assert.equal(strip(await other.evaluate(() => window.__boards.geometry())), strip(await geometry()), 'drawn alike');
    assert.deepEqual(await other.evaluate(() => window.__boards.unsettled()), []);
    const drawn = await geometry();
    await waitFor(async () => storedMismatch((await mcp('get_board', {board_id: board})).objects, drawn).length === 0,
      {message: 'written back'});
    await other.close();
  });

  await step('the layout tools leave nothing on anything, and say so', async () => {
    const board = (await mcp('create_board', {workspace_id: workspace, title: 'Laid out'})).id;
    const made = await mcp('flowchart_create', {board_id: board, x: 0, y: 0, mermaid: [
      'graph TD', '  A[Web client] -->|HTTPS| B[API]', '  A -->|websocket| C[Sync hub]', '  B -->|reads and writes| D[(Postgres)]',
      '  C -->|commits| D', '  A -->|downloads| E[Assets]', '  B -->|uploads| E', '  D -.->|replays| C',
      '  subgraph Storage', '    D', '    E', '  end', '  subgraph Live', '    C', '  end'].join('\n')});
    assert.equal(made.layout_report.ok, true, JSON.stringify(made.layout_report));
    const stickies = await mcp('add_objects', {board_id: board, objects: [
      {type: 'section', ref: 's', text: 'Notes', x: 1200, y: 0},
      ...[0, 1, 2, 3, 4].map(i => ({type: 'sticky', ref: `n${i}`, text: `Note ${i}`, x: 1200 + i * 100, y: 0, parent: 's'}))]});
    assert.ok(stickies.layout_report.overlaps.length > 0, 'stickies 100 apart overlap, and the report says so');
    const laid = await mcp('layout_objects', {board_id: board, mode: 'grid', columns: 3, within: stickies.refs.s,
      ids: [0, 1, 2, 3, 4].map(i => stickies.refs[`n${i}`])});
    assert.equal(laid.layout_report.ok, true, JSON.stringify(laid.layout_report));
    await open(board);
    assert.deepEqual(await unsettled(), []);
    const s = score(await geometry());
    for (const k of ['overlaps', 'labelCollisions', 'textOverflow', 'edgeThroughNodes', 'outOfSection', 'titleOverflow']) {
      assert.equal(s.counts[k], 0, `${k}: ${JSON.stringify(s.details[k])}`);
    }
    const b = await mcp('get_board', {board_id: board});
    assert.equal(b.layout_report.ok, true, JSON.stringify(b.layout_report));
    assert.ok(b.bounds.width > 0);
  });
});
