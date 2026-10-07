// The agent's diagram tools (server/src/agent_mermaid.rs): a flowchart and a
// sequence diagram from Mermaid, a mind map from an indented outline; what
// they make on the board (shapes by their brackets, connectors with labels,
// sections for subgraphs, layers without overlaps), what they refuse, and the
// board drawing it all in the browser.
//
//   BOARDS_URL=http://localhost:8850 node tests/server/agent-diagrams.mjs
import {BASE, api, assert, login, objects, run, step, waitFor} from './lib.mjs';

await run('agent diagrams', async browser => {
  const {page} = await login(browser, 'Diagrams');
  const errors = [];
  page.on('pageerror', e => errors.push(e.message));
  const workspaceId = await page.evaluate(() => window.__boards.workspaceId());
  const {token} = await api(page, 'account.create-api-token', {name: 'agent'});
  let rpc = 0;
  const raw = async (name, args) => (await (await fetch(`${BASE}/mcp`, {method: 'POST',
    headers: {'content-type': 'application/json', authorization: `Bearer ${token}`},
    body: JSON.stringify({jsonrpc: '2.0', id: ++rpc, method: 'tools/call', params: {name, arguments: args}})})).json()).result;
  const tool = async (name, args) => {
    const r = await raw(name, args);
    assert.ok(!r.isError, `${name}: ${r.content?.[0]?.text}`);
    return r.structuredContent;
  };
  const board = (await tool('create_board', {workspace_id: workspaceId, title: 'Diagrams'})).id;

  await step('a Mermaid flowchart becomes shapes, labeled connectors and a section, laid out in layers', async () => {
    await tool('flowchart_create', {board_id: board, x: 0, y: 0, mermaid: [
      'graph TD',
      '  A[Start] --> B{Ready?}',
      '  B -->|Yes| C([Ship it])',
      '  B -- No --> D[(Fix)]',
      '  D -.-> B',
      '  subgraph Release',
      '    C --> E((Done))',
      '  end'].join('\n')});
    const b = await tool('get_board', {board_id: board});
    const shapes = b.objects.filter(o => o.type === 'shape');
    const by = text => shapes.find(s => s.text === text);
    assert.deepEqual(['Start', 'Ready?', 'Ship it', 'Fix', 'Done'].map(t => by(t)?.shape), ['rect', 'diamond', 'pill', 'cylinder', 'ellipse']);
    assert.ok(by('Start').y < by('Ready?').y && by('Ready?').y < by('Ship it').y, 'top down');
    const connectors = b.objects.filter(o => o.type === 'connector');
    assert.equal(connectors.length, 5);
    assert.deepEqual(connectors.map(c => c.text).filter(Boolean).sort(), ['No', 'Yes']);
    const section = b.objects.find(o => o.type === 'section');
    assert.equal(section.text, 'Release');
    for (let i = 0; i < shapes.length; i++) for (let j = i + 1; j < shapes.length; j++) {
      const [p, q] = [shapes[i], shapes[j]];
      assert.ok(p.x + p.width <= q.x || q.x + q.width <= p.x || p.y + p.height <= q.y || q.y + q.height <= p.y, `${p.text} / ${q.text} overlap`);
    }
  });

  await step('a sequence diagram and a mind map from text', async () => {
    await tool('sequence_diagram_create', {board_id: board, x: 900, y: 0, mermaid:
      'sequenceDiagram\n participant U as User\n participant S as Server\n U->>S: GET /boards\n S-->>U: 200 OK'});
    await tool('mindmap_create', {board_id: board, x: 900, y: 600, text: 'Launch\n  Marketing\n    Blog post\n  Engineering'});
    const b = await tool('get_board', {board_id: board});
    assert.ok(b.objects.some(o => o.type === 'sequence-diagram' || o.type === 'sequence_diagram'), JSON.stringify(b.objects.map(o => o.type)));
    const mind = b.objects.filter(o => /mind/.test(o.type)).map(o => o.text);
    for (const t of ['Launch', 'Marketing', 'Blog post', 'Engineering']) assert.ok(mind.includes(t), t);
  });

  await step('what the tools refuse', async () => {
    const refuse = async (name, args, pattern) => {
      const r = await raw(name, args);
      assert.ok(r.isError, `${name} should fail`);
      assert.match(r.content[0].text, pattern);
    };
    await refuse('flowchart_create', {board_id: board, mermaid: 'graph TD\nA-->B\nC-->D'}, /single graph/);
    await refuse('flowchart_create', {board_id: board, mermaid: 'A --> B'}, /graph TD/);
    await refuse('sequence_diagram_create', {board_id: board, mermaid: 'graph TD'}, /sequenceDiagram/);
    await refuse('mindmap_create', {board_id: board, text: 'One\nTwo'}, /only one root/);
  });

  await step('the board draws it all', async () => {
    await page.goto(`${BASE}/?item=${board}`);
    await page.waitForFunction(() => window.__boards?.connected(), null, {timeout: 20000});
    await waitFor(async () => {
      const objs = await objects(page);
      return objs.filter(o => o.type === 'shape').length === 5 && objs.every(o => o.rendered);
    }, {timeout: 20000, message: 'drawn'});
    assert.deepEqual(errors, []);
  });
});
