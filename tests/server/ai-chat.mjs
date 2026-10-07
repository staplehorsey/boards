// The AI chat (ai.chat): a conversation with Claude that reads and edits boards
// with the MCP tools, as the user. The Messages API is a stub here: the first
// answer asks for a tool, the second is text. The server needs
// ANTHROPIC_API_KEY=test-key and ANTHROPIC_BASE_URL=http://127.0.0.1:<port>.
//
//   AI_STUB_PORT=8698 BOARDS_URL=http://localhost:8697 node tests/server/ai-chat.mjs
import http from 'node:http';
import {assert, boardWrite, join, rejects, run, step, user} from './lib-api.mjs';

const stubPort = Number(process.env.AI_STUB_PORT || 0);
if (!stubPort) { console.log('skipped: set AI_STUB_PORT (and run the server against the stub)'); process.exit(0); }

const calls = [];
let script = [];
const stub = http.createServer((req, res) => {
  let body = '';
  req.on('data', c => { body += c; });
  req.on('end', () => {
    const call = {url: req.url, key: req.headers['x-api-key'], version: req.headers['anthropic-version'], body: JSON.parse(body)};
    calls.push(call);
    const answer = script.length ? script.shift()(call) : {content: [{type: 'text', text: 'ok'}], stop_reason: 'end_turn'};
    res.statusCode = answer.status || 200;
    res.setHeader('content-type', 'application/json');
    res.end(JSON.stringify(answer));
  });
}).listen(stubPort);

await run('ai-chat', async () => {
  const alice = user('ChatAlice'), bob = user('ChatBob'), eve = user('ChatEve');
  const w = await alice.workspace();
  await join(alice, w, bob, 'viewer');
  const board = boardWrite({title: 'Chat board'});
  await alice.write(w, [board.item]);
  const objectsOf = async () => (await alice.call('items.list', {'parent-id': board.id})).filter(i => i['item-type'] === 'object');

  await step('the agent calls tools as the user and answers its final text', async () => {
    script = [
      () => ({stop_reason: 'tool_use', content: [
        {type: 'text', text: 'Adding a sticky.'},
        {type: 'tool_use', id: 'tu_1', name: 'add_objects',
          input: {board_id: board.id, objects: [{type: 'sticky', x: 100, y: 100, text: 'From the agent'}]}}]}),
      () => ({stop_reason: 'end_turn', content: [{type: 'text', text: 'I added a sticky note.'}]}),
    ];
    const out = await alice.call('ai.chat', {'workspace-id': w, 'board-id': board.id,
      messages: [{role: 'user', content: 'Add a sticky saying From the agent'}]});
    assert.equal(out.message, 'I added a sticky note.');
    assert.equal(out['tool-calls'].length, 1);
    assert.equal(out['tool-calls'][0].name, 'add_objects');
    assert.equal((await objectsOf()).length, 1);
    // What the API was sent.
    const [first, second] = calls.slice(-2);
    assert.equal(first.url, '/v1/messages');
    assert.equal(first.key, 'test-key');
    assert.equal(first.body.model, 'claude-sonnet-5-5');
    assert.match([].concat(first.body.system).map(b => b.text ?? b).join('\n'), new RegExp(board.id));
    // Prompt caching: the fixed instructions (after the tools) and the conversation.
    assert.deepEqual(first.body.system[0].cache_control, {type: 'ephemeral'});
    assert.doesNotMatch(first.body.system[0].text, new RegExp(board.id));
    assert.deepEqual(first.body.cache_control, {type: 'ephemeral'});
    assert.ok(first.body.tools.some(t => t.name === 'add_objects' && t.input_schema));
    assert.ok(!first.body.tools.some(t => ['delete_item', 'invite_member', 'share_item'].includes(t.name)));
    // The tool's result went back as the next turn.
    const last = second.body.messages.at(-1);
    assert.equal(last.role, 'user');
    assert.equal(last.content[0].type, 'tool_result');
    assert.equal(last.content[0].tool_use_id, 'tu_1');
    assert.equal(second.body.messages.at(-2).role, 'assistant');
  });

  await step('a tool that fails is told to the model, not the person', async () => {
    script = [
      () => ({stop_reason: 'tool_use', content: [{type: 'tool_use', id: 'tu_2', name: 'delete_item', input: {item_id: board.id}}]}),
      call => {
        const r = call.body.messages.at(-1).content[0];
        assert.equal(r.is_error, true);
        return {stop_reason: 'end_turn', content: [{type: 'text', text: 'I can\'t delete things from the chat.'}]};
      },
    ];
    const out = await alice.call('ai.chat', {'workspace-id': w, messages: [{role: 'user', content: 'Delete the board'}]});
    assert.match(out.message, /can't delete/);
    assert.match(out['tool-calls'][0].error, /isn't available/);
    assert.equal((await alice.call('items.get', {'item-id': board.id}))['item-id'], board.id);
  });

  await step('the conversation is sent as the turns of the person and the agent', async () => {
    script = [() => ({stop_reason: 'end_turn', content: [{type: 'text', text: 'Sure.'}]})];
    await alice.call('ai.chat', {'workspace-id': w, messages: [
      {role: 'user', content: 'Hi'}, {role: 'assistant', content: 'Hello!'}, {role: 'user', content: 'Summarize'}]});
    assert.deepEqual(calls.at(-1).body.messages.map(m => m.role), ['user', 'assistant', 'user']);
    await rejects(alice.call('ai.chat', {'workspace-id': w, messages: []}), 400);
    await rejects(alice.call('ai.chat', {'workspace-id': w, messages: [{role: 'assistant', content: 'x'}]}), 400);
  });

  await step('only editors of the workspace chat, about boards they can open', async () => {
    await rejects(bob.call('ai.chat', {'workspace-id': w, messages: [{role: 'user', content: 'Hi'}]}), 403);
    await rejects(eve.call('ai.chat', {'workspace-id': w, messages: [{role: 'user', content: 'Hi'}]}), 403);
    const ew = await eve.workspace();
    await rejects(eve.call('ai.chat', {'workspace-id': ew, 'board-id': board.id, messages: [{role: 'user', content: 'Hi'}]}), 404);
  });

  await step('a failing API is a 502', async () => {
    script = [() => ({status: 500, error: 'boom'})];
    await rejects(alice.call('ai.chat', {'workspace-id': w, messages: [{role: 'user', content: 'Hi'}]}), 502, 'ai-unavailable');
  });
});
stub.close();
