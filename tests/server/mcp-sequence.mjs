// Sequence diagrams through MCP: add_objects makes one (participants and
// events) that the app opens and draws, with the data the app writes for the
// same diagram; get_board describes it as a diagram: participants in order,
// then events with their ends, labels and dashes.
//
//   BOARDS_URL=http://localhost:8697 node tests/server/mcp-sequence.mjs
import {BASE, api, assert, login, objects, run, step, waitFor} from './lib.mjs';
import {drag} from '../../parity/lib/ui.mjs';
import {shapeDiff} from './shape.mjs';

await run('mcp sequence diagrams', async browser => {
  const {page} = await login(browser, 'SeqAlice');
  await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
  const {token} = await api(page, 'account.create-api-token', {name: 'seq'});
  const call = async (name, args) => {
    const res = await fetch(`${BASE}/mcp`, {method: 'POST', headers: {'content-type': 'application/json', authorization: `Bearer ${token}`},
      body: JSON.stringify({jsonrpc: '2.0', id: 1, method: 'tools/call', params: {name, arguments: args}})});
    const r = (await res.json()).result;
    return r;
  };
  const ok = async (name, args) => {
    const r = await call(name, args);
    assert.ok(!r.isError, `${name}: ${r.content?.[0]?.text}`);
    return r.structuredContent;
  };
  const workspace = await page.evaluate(() => window.__boards.workspaceId());
  const board = await page.evaluate(() => window.__boards.tree().find(i => i.type === 'file').id);
  let appData;

  await step('the app draws a diagram of two participants', async () => {
    await page.evaluate(() => {
      const c = $CLJS.cljs.core, flow = $CLJS.uni.flow;
      flow.dispatch_sync(c.keyword('board.sequence-diagram.compound.tool', 'select-sequence-diagram-tool'));
    });
    await drag(page, [300, 200], [760, 240], 8);
    await waitFor(async () => (await objects(page)).some(o => o.type === 'sequence-diagram'), {message: 'the diagram'});
    await page.keyboard.press('Escape');
    await page.waitForTimeout(800);
    const saved = (await ok('get_board', {board_id: board, details: true})).objects;
    appData = saved.find(o => o.type === 'sequence_diagram');
    assert.ok(appData, 'get_board names it a sequence_diagram');
    assert.equal(appData.participants.length, 2);
    assert.equal(appData.events.length, 0);
  });

  const made = await (async () => {
    const b = (await ok('create_board', {workspace_id: workspace, title: 'Sequence'})).id;
    await ok('add_objects', {board_id: b, objects: [
      {type: 'sequence_diagram', x: 100, y: 100, participants: ['Client', {name: 'Server', color: 'green'}, 'Database'],
        events: [{from: 'Client', to: 'Server', text: 'GET /boards'},
                 {from: 'Server', to: 'Database', text: 'SELECT'},
                 {from: 'Database', to: 'Server', text: 'rows', dashed: true},
                 {from: 'Server', to: 'Client', text: '200 OK', dashed: true}]}]});
    return b;
  })();

  await step('MCP writes the same data as the app for a diagram', async () => {
    const two = (await ok('create_board', {workspace_id: workspace, title: 'Two'})).id;
    await ok('add_objects', {board_id: two, objects: [{type: 'sequence_diagram', x: 100, y: 100, participants: ['Participant 1', 'Participant 2']}]});
    const mcp = (await ok('get_board', {board_id: two, details: true})).objects.find(o => o.type === 'sequence_diagram');
    const problems = shapeDiff(appData.data, mcp.data);
    assert.ok(!problems.length, `MCP's data differs from the app's:\n  ${problems.join('\n  ')}`);
  });

  await step('get_board describes it as a diagram: participants in order, then the messages', async () => {
    const d = (await ok('get_board', {board_id: made})).objects.find(o => o.type === 'sequence_diagram');
    assert.deepEqual(d.participants.map(p => [p.position, p.name]), [[0, 'Client'], [1, 'Server'], [2, 'Database']]);
    assert.equal(d.participants[1].color, 'green');
    assert.deepEqual(d.events.map(e => [e.from_name, e.to_name, e.label, e.dashed]), [
      ['Client', 'Server', 'GET /boards', false], ['Server', 'Database', 'SELECT', false],
      ['Database', 'Server', 'rows', true], ['Server', 'Client', '200 OK', true]]);
    assert.equal(d.events[0].from, d.participants[0].id);
    assert.equal(d.events[0].head, 'arrow');
    assert.equal(d.text, ['Client', 'Server', 'Database', 'Client -> Server: GET /boards', 'Server -> Database: SELECT',
      'Database --> Server: rows', 'Server --> Client: 200 OK'].join('\n'));
  });

  await step('a bad end is refused', async () => {
    const r = await call('add_objects', {board_id: made, objects: [{type: 'sequence_diagram', participants: ['A'], events: [{from: 'A', to: 'Nobody'}]}]});
    assert.ok(r.isError);
    assert.match(r.content[0].text, /no participant named/);
  });

  await step('the app opens and draws it', async () => {
    await page.goto(`${BASE}/?item=${made}`);
    await waitFor(() => page.evaluate(() => window.__boards?.connected()), {message: 'the app'});
    await waitFor(async () => (await objects(page)).some(o => o.type === 'sequence-diagram' && o.rendered), {message: 'the diagram drawn', timeout: 20000});
    const o = (await objects(page)).find(x => x.type === 'sequence-diagram');
    assert.ok(o.rect.width > 300 && o.rect.height > 100, JSON.stringify(o.rect));
  });
});
