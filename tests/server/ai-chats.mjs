// Saved agent chats (ai.chat with chat-id, ai.list-chats, ai.get-chat,
// ai.delete-chat), the model choice (ai.models, `model`), image attachments,
// and deletes the person confirms ("Delete items?") in place of a tool the
// agent can't use. The Messages API is a stub, as in ai-chat.mjs. The server
// needs ANTHROPIC_API_KEY=test-key and ANTHROPIC_BASE_URL=http://127.0.0.1:<port>.
//
//   AI_STUB_PORT=8698 BOARDS_URL=http://localhost:8697 node tests/server/ai-chats.mjs
import http from 'node:http';
import {assert, boardWrite, join, rejects, run, step, tinyPng, user, uuid} from './lib-api.mjs';

const stubPort = Number(process.env.AI_STUB_PORT || 0);
if (!stubPort) { console.log('skipped: set AI_STUB_PORT (and run the server against the stub)'); process.exit(0); }

const calls = [];
let script = [];
const stub = http.createServer((req, res) => {
  let body = '';
  req.on('data', c => { body += c; });
  req.on('end', () => {
    const call = {body: JSON.parse(body)};
    calls.push(call);
    let answer;
    try {
      answer = script.length ? script.shift()(call) : {content: [{type: 'text', text: 'ok'}], stop_reason: 'end_turn'};
    } catch (e) {
      console.error('stub:', e.message);
      answer = {status: 500};
    }
    res.statusCode = answer.status || 200;
    res.setHeader('content-type', 'application/json');
    res.end(JSON.stringify(answer));
  });
}).listen(stubPort);

const text = t => () => ({stop_reason: 'end_turn', content: [{type: 'text', text: t}]});
const use = (name, input, id = `tu_${Math.random().toString(36).slice(2)}`) =>
  () => ({stop_reason: 'tool_use', content: [{type: 'text', text: 'Working on it.'}, {type: 'tool_use', id, name, input}]});
const lastResult = call => call.body.messages.at(-1).content[0];

await run('ai-chats', async () => {
  const alice = user('ChatsAlice'), bob = user('ChatsBob'), eve = user('ChatsEve');
  const w = await alice.workspace();
  await join(alice, w, bob, 'member');
  const board = boardWrite({title: 'Chats board'});
  await alice.write(w, [board.item]);
  const objects = async () => (await alice.call('items.list', {'parent-id': board.id})).filter(i => i['item-type'] === 'object' && !i.deleted);
  const chatId = uuid();
  const png = tinyPng.toString('base64');

  await step('the server lists its models, the first the default, and takes only those', async () => {
    const m = await alice.call('ai.models');
    assert.deepEqual(m.models.map(x => x.id), ['claude-sonnet-5-5', 'claude-opus-5-5', 'claude-haiku-4-5']);
    assert.equal(m.default, 'claude-sonnet-5-5');
    assert.equal(m.models[0].label, 'Sonnet 5.5');
    await rejects(alice.call('ai.chat', {'workspace-id': w, 'chat-id': uuid(), text: 'Hi', model: 'gpt-4'}), 400);
  });

  await step('a turn with an image starts a saved chat: the image goes before the text', async () => {
    script = [
      use('add_objects', {board_id: board.id, objects: [
        {type: 'sticky', x: 0, y: 0, text: 'Keep me'}, {type: 'sticky', x: 300, y: 0, text: 'Old idea'}]}),
      text('I added two notes.'),
    ];
    const out = await alice.call('ai.chat', {'workspace-id': w, 'board-id': board.id, 'chat-id': chatId,
      text: 'Copy this sketch as two notes', images: [{'media-type': 'image/png', data: png}]});
    assert.equal(out['chat-id'], chatId);
    assert.equal(out.message, 'I added two notes.');
    const first = calls.at(-2).body;
    assert.equal(first.model, 'claude-sonnet-5-5');
    assert.deepEqual(first.messages[0].content.map(c => c.type), ['image', 'text']);
    assert.deepEqual(first.messages[0].content[0].source, {type: 'base64', media_type: 'image/png', data: png});
    assert.ok(first.tools.some(t => t.name === 'delete_objects' && t.input_schema.properties.reason));
    assert.ok(!first.tools.some(t => ['share_item', 'invite_member', 'export'].includes(t.name)));
    assert.equal((await objects()).length, 2);
  });

  await step('the chat is kept on the server: listed, and read back with its turns and images', async () => {
    const list = await alice.call('ai.list-chats', {'workspace-id': w});
    assert.equal(list.length, 1);
    assert.equal(list[0]['chat-id'], chatId);
    assert.equal(list[0].title, 'Copy this sketch as two notes');
    const chat = await alice.call('ai.get-chat', {'chat-id': chatId});
    assert.deepEqual(chat.messages.map(m => m.role), ['user', 'assistant']);
    assert.equal(chat.messages[0].images[0].data, png);
    assert.equal(chat.messages[1]['tool-calls'][0].name, 'add_objects');
    assert.equal(chat.confirm, undefined);
  });

  await step('the next turn carries the conversation, with the model chosen', async () => {
    script = [text('Two notes.')];
    await alice.call('ai.chat', {'workspace-id': w, 'chat-id': chatId, text: 'How many notes?', model: 'claude-haiku-4-5'});
    const body = calls.at(-1).body;
    assert.equal(body.model, 'claude-haiku-4-5');
    assert.deepEqual(body.messages.map(m => m.role), ['user', 'assistant', 'user']);
    assert.equal(body.messages[1].content, 'I added two notes.');
    assert.equal(body.messages[2].content, 'How many notes?');
  });

  const oldIdea = async () => (await objects()).find(o => JSON.stringify(o).includes('Old idea'));

  await step('a delete waits for the person: "Delete items?" with what would go', async () => {
    const target = await oldIdea();
    const before = calls.length;
    script = [use('delete_objects', {board_id: board.id, ids: [target['item-id']], reason: 'It is out of date.'}, 'tu_del1')];
    const out = await alice.call('ai.chat', {'workspace-id': w, 'chat-id': chatId, text: 'Remove the old idea'});
    assert.equal(out.stop, 'confirm');
    assert.equal(out.confirm.title, 'Delete items?');
    assert.equal(out.confirm.count, 1);
    assert.deepEqual(out.confirm.items, [{label: 'Old idea', kind: 'board-object'}]);
    assert.equal(out.confirm['confirm-label'], 'Delete 1 item');
    assert.equal(out.confirm.explanation, 'It is out of date.');
    assert.equal(out.confirm['timeout-seconds'], 20);
    assert.equal(calls.length, before + 1);
    assert.ok(await oldIdea(), 'nothing deleted yet');
    // A reload finds it waiting.
    const chat = await alice.call('ai.get-chat', {'chat-id': chatId});
    assert.equal(chat.confirm['confirmation-id'], out.confirm['confirmation-id']);

    // Deny: the model is told, as the outcome (not an error), and goes on.
    script = [call => {
      const r = lastResult(call);
      assert.equal(r.tool_use_id, 'tu_del1');
      assert.equal(r.content, 'Cancelled by user.');
      assert.equal(r.is_error, undefined);
      return text('OK, I left it.')();
    }];
    const denied = await alice.call('ai.chat', {'workspace-id': w, 'chat-id': chatId,
      confirmation: {id: out.confirm['confirmation-id'], approve: false}});
    assert.equal(denied.message, 'OK, I left it.');
    assert.equal(denied['tool-calls'].at(-1).error, 'Cancelled by user.');
    assert.ok(await oldIdea());
    // Answered once only.
    await rejects(alice.call('ai.chat', {'workspace-id': w, 'chat-id': chatId,
      confirmation: {id: out.confirm['confirmation-id'], approve: true}}), 409, 'confirmation-gone');
    assert.ok(await oldIdea());
  });

  await step('no answer in 20 s is a timeout the model hears about', async () => {
    const target = await oldIdea();
    script = [use('delete_objects', {board_id: board.id, ids: [target['item-id']]})];
    const out = await alice.call('ai.chat', {'workspace-id': w, 'chat-id': chatId, text: 'Remove it after all'});
    assert.equal(out.confirm.explanation, undefined);
    script = [call => {
      assert.match(lastResult(call).content, /^Cancelled: confirmation timed out \(no response within 20s\)/);
      return text('You didn\'t answer, so I left it.')();
    }];
    await alice.call('ai.chat', {'workspace-id': w, 'chat-id': chatId,
      confirmation: {id: out.confirm['confirmation-id'], approve: false, timeout: true}});
    assert.ok(await oldIdea());
  });

  await step('approving deletes (undoably); "Always Allow" stops asking in this chat', async () => {
    const target = await oldIdea();
    script = [use('delete_objects', {board_id: board.id, ids: [target['item-id']]})];
    const out = await alice.call('ai.chat', {'workspace-id': w, 'chat-id': chatId, text: 'Delete the old idea'});
    script = [call => {
      assert.match(lastResult(call).content, /"ok":true/);
      return text('Deleted it.')();
    }];
    const done = await alice.call('ai.chat', {'workspace-id': w, 'chat-id': chatId,
      confirmation: {id: out.confirm['confirmation-id'], approve: true, always: true}});
    assert.equal(done.message, 'Deleted it.');
    assert.equal(await oldIdea(), undefined);
    const keep = (await objects())[0];
    script = [use('delete_objects', {board_id: board.id, ids: [keep['item-id']]}), text('Gone.')];
    const again = await alice.call('ai.chat', {'workspace-id': w, 'chat-id': chatId, text: 'And the other one'});
    assert.equal(again.confirm, undefined);
    assert.equal(again.message, 'Gone.');
    assert.equal((await objects()).length, 0);
  });

  await step('a new chat asks again; a question left unanswered ends that turn', async () => {
    const other = uuid();
    script = [use('delete_item', {item_id: board.id, reason: 'Not needed'})];
    const out = await alice.call('ai.chat', {'workspace-id': w, 'chat-id': other, text: 'Delete this board'});
    assert.deepEqual(out.confirm.items, [{label: 'Chats board', kind: 'workspace-item'}]);
    script = [text('Hello.')];
    await alice.call('ai.chat', {'workspace-id': w, 'chat-id': other, text: 'Never mind, hi'});
    const chat = await alice.call('ai.get-chat', {'chat-id': other});
    assert.deepEqual(chat.messages.map(m => m.role), ['user', 'assistant', 'user', 'assistant']);
    assert.match(chat.messages[1].text, /wasn't confirmed/);
    assert.equal(chat.confirm, undefined);
    assert.equal((await alice.call('items.get', {'item-id': board.id}))['item-id'], board.id);
    await rejects(alice.call('ai.chat', {'workspace-id': w, 'chat-id': other,
      confirmation: {id: out.confirm['confirmation-id'], approve: true}}), 409);
    assert.equal((await alice.call('ai.list-chats', {'workspace-id': w})).length, 2);
  });

  await step('chats are their owner\'s alone', async () => {
    await rejects(bob.call('ai.get-chat', {'chat-id': chatId}), 404);
    await rejects(bob.call('ai.delete-chat', {'chat-id': chatId}), 404);
    await rejects(bob.call('ai.chat', {'workspace-id': w, 'chat-id': chatId, text: 'Hi'}), 404);
    assert.deepEqual(await bob.call('ai.list-chats', {'workspace-id': w}), []);
    await rejects(eve.call('ai.list-chats', {'workspace-id': w}), 403);
    // Another workspace's id can't reach the chat either.
    const ew = await eve.workspace();
    await rejects(eve.call('ai.chat', {'workspace-id': ew, 'chat-id': chatId, text: 'Hi'}), 404);
    await rejects(bob.call('ai.chat', {'workspace-id': w, 'chat-id': chatId,
      confirmation: {id: uuid(), approve: true}}), 409);
  });

  await step('nothing is offered for confirming that the person could not delete', async () => {
    const ew = await eve.workspace();
    const secret = boardWrite({title: 'Eve secret plans'});
    await eve.write(ew, [secret.item]);
    script = [use('delete_item', {item_id: secret.id}), call => {
      assert.equal(lastResult(call).is_error, true);
      return text('I could not.')();
    }];
    const out = await alice.call('ai.chat', {'workspace-id': w, 'chat-id': uuid(), text: 'Delete board X'});
    assert.equal(out.confirm, undefined);
    assert.ok(!JSON.stringify(out).includes('secret plans'));
    assert.equal((await eve.call('items.get', {'item-id': secret.id}))['item-id'], secret.id);
  });

  await step('"Ask agent..." from a folder: the model is told it, and only of one the person may add to', async () => {
    script = [call => {
      assert.match([].concat(call.body.system).map(b => b.text ?? b).join('\n'), new RegExp(`from the folder ${board.id} \\("Chats board"\\)`));
      return text('OK.')();
    }];
    await alice.call('ai.chat', {'workspace-id': w, 'chat-id': uuid(), text: 'Add a page', 'parent-id': board.id});
    const ew = await eve.workspace();
    const elsewhere = boardWrite({title: 'Eve folder'});
    await eve.write(ew, [elsewhere.item]);
    await rejects(alice.call('ai.chat', {'workspace-id': w, 'chat-id': uuid(), text: 'x', 'parent-id': elsewhere.id}), 404);
    // A viewer of the workspace can't chat at all; a member who can't edit the folder is refused.
    await rejects(eve.call('ai.chat', {'workspace-id': w, 'chat-id': uuid(), text: 'x', 'parent-id': board.id}), 403);
  });

  await step('images are checked', async () => {
    const bad = async (images, re) => {
      const e = await rejects(alice.call('ai.chat', {'workspace-id': w, 'chat-id': uuid(), text: 'x', images}), 400);
      if (re) assert.match(JSON.stringify(e?.body ?? ''), re);
    };
    await bad([{'media-type': 'image/svg+xml', data: png}]);
    await bad([{'media-type': 'image/png', data: '%%%'}]);
    await bad(Array.from({length: 6}, () => ({'media-type': 'image/png', data: png})));
    await rejects(alice.call('ai.chat', {'workspace-id': w, 'chat-id': uuid(), text: '  '}), 400);
  });

  await step('a failed turn is kept as such, and the chat can be deleted', async () => {
    script = [() => ({status: 500})];
    await rejects(alice.call('ai.chat', {'workspace-id': w, 'chat-id': chatId, text: 'Anything'}), 502, 'ai-unavailable');
    const chat = await alice.call('ai.get-chat', {'chat-id': chatId});
    assert.equal(chat.messages.at(-1).error, true);
    // Errors don't go back to the model.
    script = [text('Fine.')];
    await alice.call('ai.chat', {'workspace-id': w, 'chat-id': chatId, text: 'Retry'});
    assert.ok(!calls.at(-1).body.messages.some(m => JSON.stringify(m.content).includes('refused')));
    await alice.call('ai.delete-chat', {'chat-id': chatId});
    await rejects(alice.call('ai.get-chat', {'chat-id': chatId}), 404);
  });
});
stub.close();
