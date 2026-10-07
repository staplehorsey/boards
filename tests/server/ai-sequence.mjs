// The agent's view of a sequence diagram (server/src/agent_sequence.rs, the
// original's sequence_diagram_read and sequence_diagram_edit, Tqg): with a
// diagram selected, the agent is told so, reads its participants and
// messages as EDNL and edits it (renames, types, new participants and
// messages, moves, deletes) in one call; mistakes come back to the model
// with what to do. The Messages API is a stub that plays the model.
//
//   AI_STUB_PORT=8851 BOARDS_URL=http://localhost:8850 node tests/server/ai-sequence.mjs
//   (the server with ANTHROPIC_API_KEY=test-key, ANTHROPIC_BASE_URL=http://127.0.0.1:8851)
import http from 'node:http';
import {randomUUID as uuid} from 'node:crypto';
import {BASE, assert, boardWrite, join, run, step, user} from './lib-api.mjs';

const stubPort = Number(process.env.AI_STUB_PORT || 0);
if (!stubPort) { console.log('skipped: set AI_STUB_PORT (and run the server against the stub)'); process.exit(0); }

const calls = [];
let script = [];
const stub = http.createServer((req, res) => {
  let body = '';
  req.on('data', c => { body += c; });
  req.on('end', () => {
    const call = {url: req.url, body: JSON.parse(body)};
    calls.push(call);
    let answer;
    try {
      answer = script.length ? script.shift()(call) : {content: [{type: 'text', text: 'ok'}], stop_reason: 'end_turn'};
      // A step may answer with another step (tool(…), done(…)).
      if (typeof answer === 'function') answer = answer(call);
    } catch (e) {
      // A failed check in the stub fails the turn, and the test with it.
      answer = {content: [{type: 'text', text: `STUB CHECK FAILED: ${e.message}`}], stop_reason: 'end_turn'};
    }
    res.setHeader('content-type', 'application/json');
    res.end(JSON.stringify(answer));
  });
}).listen(stubPort);
stub.unref();

const tool = (id, name, input) => () => ({stop_reason: 'tool_use', content: [{type: 'tool_use', id, name, input}]});
const done = text => () => ({stop_reason: 'end_turn', content: [{type: 'text', text}]});
/** The result of the last tool call, as the model got it. */
const result = call => {
  const r = call.body.messages.at(-1).content.find(c => c.type === 'tool_result');
  return {error: r.is_error === true, text: typeof r.content === 'string' ? r.content : r.content.map(c => c.text).join('')};
};
const json = call => JSON.parse(result(call).text);
/** EDNL lines as {kind, id, attrs-text, label}. */
const lines = ednl => ednl.split('\n').map(l => {
  const m = l.match(/^\[:(participant|message) \{(.*?)\}(?: "(.*)")?\]$/);
  assert.ok(m, `an EDNL line: ${l}`);
  const attr = k => (m[2].match(new RegExp(`:${k} (?:"([^"]*)"|(:[a-z-]+))`)) || [])
    .slice(1).find(x => x !== undefined);
  return {kind: m[1], id: attr('id'), from: attr('from'), to: attr('to'), type: attr('type'), deco: attr('deco'), head: attr('head'), label: m[3] ?? ''};
});

await run('agent and sequence diagrams', async () => {
  const ann = user('SeqAnn'), vic = user('SeqVic');
  const w = await ann.workspace();
  await join(ann, w, vic, 'viewer');
  const board = boardWrite({title: 'Sequence board'});
  await ann.write(w, [board.item]);
  const chat = uuid();
  const ask = (text, extra = {}) => ann.call('ai.chat', {'workspace-id': w, 'chat-id': chat, 'board-id': board.id, text, ...extra});
  let sd, read;

  await step('a diagram made from Mermaid; the tools are offered', async () => {
    script = [
      tool('t1', 'sequence_diagram_create', {board_id: board.id,
        mermaid: 'sequenceDiagram\n  actor Client\n  participant Server\n  Client->>Server: GET /items\n  Server-->>Client: 200 OK'}),
      call => {
        assert.ok(['sequence_diagram_read', 'sequence_diagram_edit'].every(n => call.body.tools.some(t => t.name === n)));
        sd = json(call).ids[0];
        return done('Made it.');
      },
    ];
    await ask('Draw the request');
    assert.ok(sd, 'the diagram\'s id');
  });

  await step('selected, the agent is told so and reads it as EDNL', async () => {
    script = [
      call => {
        const system = [].concat(call.body.system).map(b => b.text ?? b).join('\n');
        assert.match(system, new RegExp(`Selected on it: ${sd} \\(sequence_diagram\\)`));
        assert.match(system, /sequence_diagram_read/);
        return tool('t2', 'sequence_diagram_read', {sd_id: sd})();
      },
      call => {
        read = lines(json(call).ednl);
        return done('It has a client and a server.');
      },
    ];
    const out = await ask('What is in this diagram?', {'selected-ids': [sd, uuid()]});
    assert.equal(out.message, 'It has a client and a server.');
    assert.deepEqual(read.map(l => [l.kind, l.label]), [['participant', 'Client'], ['participant', 'Server'], ['message', 'GET /items'], ['message', '200 OK']]);
    assert.equal(read[0].type, ':actor');
    assert.equal(read[3].deco, ':dashes');
    assert.equal(read[2].from, read[0].id);
    assert.equal(read[2].to, read[1].id);
    assert.ok(read.every(l => /^[0-9a-f]{6,}$/.test(l.id)), 'short ids');
  });

  await step('one edit renames, sets types, adds a participant and messages, moves and deletes', async () => {
    const [client, server, get, ok] = read;
    let edited;
    script = [
      tool('t3', 'sequence_diagram_edit', {sd_id: sd,
        update: [[server.id, '[:participant {:type :boundary} "API"]'], [ok.id, '[:message {:head :none} "200 OK (cached)"]']],
        insert_after: {
          participants: [[server.id, ['[:participant {:id "db" :type :database} "Database"]']]],
          messages: [[get.id, ['[:message {:id "q" :from "' + server.id + '" :to "db"} "SELECT"]',
                               '[:message {:id "r" :from "db" :to "' + server.id + '" :deco :dashes} "rows"]']]]},
        // After the new one: placeholders work as anchors here too.
        move_after: [[client.id, "db"]]}),
      call => {
        assert.equal(result(call).error, false, result(call).text);
        edited = json(call);
        return done('Added the database.');
      },
    ];
    await ask('Add a database behind the server, and put the client on the right');
    assert.equal(edited.summary, 'Participants: 1 created, 2 updated | Messages: 2 created, 1 updated');
    assert.deepEqual(Object.keys(edited.created).sort(), ['db', 'q', 'r']);
    const now = lines(edited.ednl);
    assert.deepEqual(now.filter(l => l.kind === 'participant').map(l => [l.label, l.type]),
      [['API', ':boundary'], ['Database', ':database'], ['Client', ':actor']]);
    assert.deepEqual(now.filter(l => l.kind === 'message').map(l => l.label), ['GET /items', 'SELECT', 'rows', '200 OK (cached)']);
    const db = edited.created.db;
    assert.equal(now.find(l => l.label === 'SELECT').to, db);
    assert.equal(now.find(l => l.label === 'rows').deco, ':dashes');
    assert.equal(now.find(l => l.label === '200 OK (cached)').head, ':none');

    // Deleting a participant takes its messages along.
    script = [
      tool('t4', 'sequence_diagram_edit', {sd_id: sd, delete: [db]}),
      call => { edited = json(call); return done('Removed it.'); },
    ];
    await ask('Remove the database');
    assert.equal(edited.summary, 'Participants: 1 deleted | Messages: 2 deleted');
    assert.deepEqual(lines(edited.ednl).map(l => l.label), ['API', 'Client', 'GET /items', '200 OK (cached)']);
  });

  await step('mistakes go back to the model with what to do', async () => {
    let errors = [];
    script = [
      tool('t5', 'sequence_diagram_edit', {sd_id: sd, insert_after: {messages: [[null, ['[:message {:from "nobody" :to "x"} "?"]']]]}}),
      call => { errors.push(result(call)); return tool('t6', 'sequence_diagram_edit', {sd_id: sd, update: [[read[2].id, '[:participant {} "x"']]})(); },
      call => { errors.push(result(call)); return tool('t7', 'sequence_diagram_read', {sd_id: board.id})(); },
      call => { errors.push(result(call)); return done('Sorry.'); },
    ];
    await ask('Break it');
    assert.ok(errors.every(e => e.error), JSON.stringify(errors));
    assert.match(errors[0].text, /Participant not found: nobody/);
    assert.match(errors[1].text, /Invalid EDNL syntax/);
    assert.match(errors[2].text, /isn't a sequence diagram/);
  });

  await step('through MCP, a viewer reads diagrams but can\'t edit them', async () => {
    const {token} = await vic.call('account.create-api-token', {name: 'agent'});
    const mcp = async (name, args) => (await (await fetch(`${BASE}/mcp`, {method: 'POST',
      headers: {'content-type': 'application/json', authorization: `Bearer ${token}`},
      body: JSON.stringify({jsonrpc: '2.0', id: 1, method: 'tools/call', params: {name, arguments: args}})})).json()).result;
    const ok = await mcp('sequence_diagram_read', {sd_id: sd});
    assert.ok(!ok.isError, JSON.stringify(ok));
    assert.match(ok.content[0].text, /:participant/);
    const no = await mcp('sequence_diagram_edit', {sd_id: sd, delete: [read[2].id]});
    assert.equal(no.isError, true, JSON.stringify(no));
  });
  stub.close();
});
