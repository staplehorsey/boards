// Bring your own AI (server/src/ai_keys.rs, ai_provider.rs): a person's or a
// workspace's own key, for a provider and model; the agent runs on it
// through the provider's API (here an OpenAI-compatible stub, the same one
// that stands in for Anthropic), its turns spend no credits and are recorded
// as `byo`; admins choose whether members may use their own keys; keys are
// never answered back (only the last 4), nor in exports, nor in the logs.
//
//   AI_STUB_PORT=8851 BOARDS_URL=http://localhost:8850 node tests/server/ai-byo.mjs
//   (the server with AI_KEYS_SECRET, scripts/dev-server.sh sets one; SERVER_LOG=<its log>
//   checks the log too. Against a server without ANTHROPIC_API_KEY it checks the
//   "add a key" answer instead of the server key.)
import http from 'node:http';
import {readFile} from 'node:fs/promises';
import {inflateRawSync} from 'node:zlib';
import {BASE, assert, boardWrite, join, rejects, run, step, user} from './lib-api.mjs';

const stubPort = Number(process.env.AI_STUB_PORT || 0);
if (!stubPort) { console.log('skipped: set AI_STUB_PORT (and run the server against the stub)'); process.exit(0); }
const STUB = `http://127.0.0.1:${stubPort}/v1`;
const PERSONAL = 'sk-byo-personal-Zq81mN3kLp07Xw5c';
const WORKSPACE = 'sk-byo-workspace-Hd62Rt9vBn44Qe1u';

const calls = [];
let script = [];
const stub = http.createServer((req, res) => {
  let body = '';
  req.on('data', c => { body += c; });
  req.on('end', () => {
    const call = {method: req.method, url: req.url, auth: req.headers.authorization, key: req.headers['x-api-key'], body: body ? JSON.parse(body) : null};
    calls.push(call);
    let answer;
    if (req.url.endsWith('/models')) {
      answer = {object: 'list', data: [{id: 'llama-test', object: 'model'}, {id: 'qwen-test', object: 'model'}]};
    } else if (call.auth === 'Bearer sk-wrong-key-000000000000') {
      // As OpenAI says it: the key, partly, in the message.
      answer = {status: 401, error: {message: 'Incorrect API key provided: sk-wrong-key-000000000000.', type: 'invalid_request_error'}};
    } else if (script.length) {
      answer = script.shift()(call);
    } else if (req.url === '/v1/messages') {
      answer = {content: [{type: 'text', text: 'server key'}], stop_reason: 'end_turn', usage: {input_tokens: 5, output_tokens: 2}};
    } else {
      answer = {choices: [{index: 0, finish_reason: 'stop', message: {role: 'assistant', content: 'OK'}}], usage: {prompt_tokens: 9, completion_tokens: 1}};
    }
    res.statusCode = answer.status || 200;
    res.setHeader('content-type', 'application/json');
    res.end(JSON.stringify(answer.status ? {error: answer.error} : answer));
  });
}).listen(stubPort);

function unzip(bytes) {
  const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
  let end = bytes.length - 22;
  while (end >= 0 && view.getUint32(end, true) !== 0x06054b50) end--;
  const out = [];
  let p = view.getUint32(end + 16, true);
  for (let i = 0; i < view.getUint16(end + 10, true); i++) {
    const method = view.getUint16(p + 10, true), size = view.getUint32(p + 20, true);
    const nameLength = view.getUint16(p + 28, true), local = view.getUint32(p + 42, true);
    const start = local + 30 + view.getUint16(local + 26, true) + view.getUint16(local + 28, true);
    const data = bytes.subarray(start, start + size);
    out.push((method === 8 ? inflateRawSync(data) : Buffer.from(data)).toString('utf8'));
    p += 46 + nameLength + view.getUint16(p + 30, true) + view.getUint16(p + 32, true);
  }
  return out.join('\n');
}

const noKeys = text => !text.includes(PERSONAL) && !text.includes(WORKSPACE) && !text.includes(PERSONAL.slice(0, 16)) && !text.includes(WORKSPACE.slice(0, 16));

await run('bring your own AI', async () => {
  const ann = user('ByoAnn'), mia = user('ByoMia');
  const w = await ann.workspace();
  await join(ann, w, mia, 'member');
  const board = boardWrite({title: 'BYO board'});
  await ann.write(w, [board.item]);
  const me = await ann.call('account.get-user');
  const serverKey = me['ai-server-key?'];
  const say = (who, text) => who.call('ai.chat', {'workspace-id': w, 'board-id': board.id, messages: [{role: 'user', content: text}]});

  await step('the providers, and the settings before any key', async () => {
    assert.equal(me['ai?'], true, 'AI shows: people may bring a key');
    const {providers} = await ann.call('ai.providers');
    assert.deepEqual(providers.map(p => p.id), ['anthropic', 'openrouter', 'openai', 'gemini', 'xai', 'mistral', 'openai-compatible']);
    assert.equal(providers.find(p => p.id === 'openai-compatible')['base-url?'], true);
    const s = await ann.call('ai.get-settings', {'workspace-id': w});
    assert.equal(s['byo?'], true);
    assert.equal(s['allow-personal?'], true);
    assert.equal(s.personal, null);
    assert.equal(s.workspace, null);
    if (serverKey) {
      assert.equal(s.using.source, 'server');
    } else {
      // No key anywhere: the app is told to show how to add one.
      assert.equal(s.using, null);
      await rejects(say(ann, 'Hi'), 501, 'ai-no-key');
      assert.equal((await ann.call('ai.models', {'workspace-id': w}))['setup?'], true);
    }
  });

  await step('a model list and a connection test with a key before saving it', async () => {
    const {models} = await ann.call('ai.list-provider-models', {'workspace-id': w, scope: 'personal', provider: 'openai-compatible', 'base-url': STUB, key: PERSONAL});
    assert.deepEqual(models.map(m => m.id), ['llama-test', 'qwen-test']);
    assert.equal(calls.at(-1).auth, `Bearer ${PERSONAL}`);
    const ok = await ann.call('ai.test-connection', {'workspace-id': w, scope: 'personal', provider: 'openai-compatible', 'base-url': STUB, key: PERSONAL, model: 'llama-test'});
    assert.equal(ok.ok, true, JSON.stringify(ok));
    const bad = await ann.call('ai.test-connection', {'workspace-id': w, scope: 'personal', provider: 'openai-compatible', 'base-url': STUB, key: 'sk-wrong-key-000000000000', model: 'llama-test'});
    assert.equal(bad.ok, false);
    assert.match(bad.error, /401/);
    assert.ok(!bad.error.includes('sk-wrong-key'), `the key is taken out of the provider's message: ${bad.error}`);
    // Only http(s), with the provider's key where it needs one.
    await rejects(ann.call('ai.set-key', {'workspace-id': w, scope: 'personal', provider: 'openai-compatible', 'base-url': 'file:///etc/passwd', model: 'x'}), 400);
    await rejects(ann.call('ai.set-key', {'workspace-id': w, scope: 'personal', provider: 'openai', model: 'gpt-x'}), 400);
    await rejects(ann.call('ai.set-key', {'workspace-id': w, scope: 'personal', provider: 'nope', key: 'k'}), 400);
  });

  await step('a personal key: saved encrypted, shown only by its last 4, used for the agent with no credits', async () => {
    const saved = await ann.call('ai.set-key', {'workspace-id': w, scope: 'personal', provider: 'openai-compatible', 'base-url': STUB, key: PERSONAL, model: 'llama-test'});
    assert.equal(saved['key-last4'], PERSONAL.slice(-4));
    assert.ok(noKeys(JSON.stringify(saved)));
    const s = await ann.call('ai.get-settings', {'workspace-id': w});
    assert.ok(noKeys(JSON.stringify(s)));
    assert.deepEqual([s.using.source, s.using.provider, s.using.model], ['personal', 'openai-compatible', 'llama-test']);
    assert.ok(noKeys(JSON.stringify(await ann.call('account.get-user'))));
    const models = await ann.call('ai.models', {'workspace-id': w});
    assert.equal(models.default, 'llama-test');
    assert.equal(models.source, 'personal');

    // The agent's tool call through the OpenAI format, and its result back.
    script = [
      () => ({choices: [{index: 0, finish_reason: 'tool_calls', message: {role: 'assistant', content: null, tool_calls: [
        {id: 'call_byo1', type: 'function', function: {name: 'add_objects',
          arguments: JSON.stringify({board_id: board.id, objects: [{type: 'sticky', x: 0, y: 0, text: 'From my own key'}]})}}]}}],
        usage: {prompt_tokens: 2000, completion_tokens: 30, prompt_tokens_details: {cached_tokens: 1536}}}),
      call => {
        const last = call.body.messages.at(-1);
        assert.equal(last.role, 'tool');
        assert.equal(last.tool_call_id, 'call_byo1');
        return {choices: [{index: 0, finish_reason: 'stop', message: {role: 'assistant', content: 'Added it.'}}], usage: {prompt_tokens: 2100, completion_tokens: 4}};
      },
    ];
    const before = calls.length;
    const out = await say(ann, 'Add a sticky');
    assert.equal(out.message, 'Added it.');
    assert.equal(out['tool-calls'][0].name, 'add_objects');
    const first = calls[before];
    assert.equal(first.url, '/v1/chat/completions');
    assert.equal(first.auth, `Bearer ${PERSONAL}`);
    assert.equal(first.body.model, 'llama-test');
    assert.equal(first.body.messages[0].role, 'system');
    assert.ok(first.body.tools.some(t => t.type === 'function' && t.function.name === 'add_objects'));
    const objects = (await ann.call('items.list', {'parent-id': board.id})).filter(i => i['item-type'] === 'object');
    assert.equal(objects.length, 1);
    const u = await ann.call('ai.usage', {'workspace-id': w});
    const llama = u['by-model'].find(m => m.model === 'llama-test');
    assert.equal(llama.credits, 0, 'own key: no credits');
    assert.ok(llama.requests >= 2);
    assert.ok(llama['cache-read-tokens'] >= 1536);
  });

  await step('a workspace key: admins only; members use their own unless admins require the workspace\'s', async () => {
    await rejects(mia.call('ai.set-key', {'workspace-id': w, scope: 'workspace', provider: 'openai-compatible', 'base-url': STUB, key: WORKSPACE, model: 'qwen-test'}), 403);
    await ann.call('ai.set-key', {'workspace-id': w, scope: 'workspace', provider: 'openai-compatible', 'base-url': STUB, key: WORKSPACE, model: 'qwen-test'});
    // The saved key never goes elsewhere: not tested or listed by members, not sent
    // to another address without being given again.
    await rejects(mia.call('ai.test-connection', {'workspace-id': w, scope: 'workspace'}), 403);
    await rejects(mia.call('ai.list-provider-models', {'workspace-id': w, scope: 'workspace', provider: 'openai-compatible', 'base-url': `${STUB}/elsewhere`}), 403);
    await rejects(ann.call('ai.list-provider-models', {'workspace-id': w, scope: 'workspace', provider: 'openai-compatible', 'base-url': `${STUB}/elsewhere`}), 400);
    await rejects(ann.call('ai.set-key', {'workspace-id': w, scope: 'workspace', provider: 'openai-compatible', 'base-url': `${STUB}/elsewhere`, model: 'qwen-test'}), 400);
    const asMember = await mia.call('ai.get-settings', {'workspace-id': w});
    assert.equal(asMember.workspace.model, 'qwen-test');
    assert.equal(asMember.workspace['key-last4'], null, 'members don\'t see even the last 4');
    assert.equal(asMember.using.source, 'workspace');
    let n = calls.length;
    await say(mia, 'Hi');
    assert.equal(calls[n].auth, `Bearer ${WORKSPACE}`);
    // Ann's own key wins for her, until personal keys are turned off.
    n = calls.length;
    await say(ann, 'Hi');
    assert.equal(calls[n].auth, `Bearer ${PERSONAL}`);
    await rejects(mia.call('ai.set-policy', {'workspace-id': w, 'allow-personal': false}), 403);
    await ann.call('ai.set-policy', {'workspace-id': w, 'allow-personal': false});
    n = calls.length;
    await say(ann, 'Hi');
    assert.equal(calls[n].auth, `Bearer ${WORKSPACE}`);
    assert.equal(calls[n].body.model, 'qwen-test');
    await ann.call('ai.set-policy', {'workspace-id': w, 'allow-personal': true});
    // Changing the model keeps the saved key.
    await ann.call('ai.set-key', {'workspace-id': w, scope: 'workspace', provider: 'openai-compatible', 'base-url': STUB, model: 'llama-test'});
    n = calls.length;
    await say(mia, 'Hi');
    assert.deepEqual([calls[n].auth, calls[n].body.model], [`Bearer ${WORKSPACE}`, 'llama-test']);
  });

  await step('ideas use the key in use too', async () => {
    script = [() => ({choices: [{index: 0, finish_reason: 'stop', message: {role: 'assistant', content: '["One", "Two"]'}}], usage: {prompt_tokens: 20, completion_tokens: 5}})];
    const n = calls.length;
    const out = await ann.call('ai.generate-ideas', {'workspace-id': w, topic: 'Plans', count: 2});
    assert.deepEqual(out.ideas, ['One', 'Two']);
    assert.equal(calls[n].auth, `Bearer ${PERSONAL}`);
  });

  await step('keys appear in no answer, export or log', async () => {
    const r = await fetch(`${BASE}/api/workspace.export`, {method: 'POST', headers: {'content-type': 'application/json', 'x-dev-user': ann.email},
      body: JSON.stringify({params: {'workspace-id': w}})});
    assert.equal(r.status, 200);
    assert.ok(noKeys(unzip(Buffer.from(await r.arrayBuffer()))), 'not in the export');
    for (const [who, action, params] of [[ann, 'ai.get-settings', {'workspace-id': w}], [mia, 'ai.get-settings', {'workspace-id': w}],
      [ann, 'ai.models', {'workspace-id': w}], [ann, 'ai.usage', {'workspace-id': w}], [ann, 'account.get-user', {}]]) {
      assert.ok(noKeys(JSON.stringify(await who.call(action, params))), action);
    }
    if (process.env.SERVER_LOG) assert.ok(noKeys(await readFile(process.env.SERVER_LOG, 'utf8')), 'not in the server log');
  });

  await step('removing the keys falls back to the server\'s key (or asks for one)', async () => {
    await rejects(mia.call('ai.remove-key', {'workspace-id': w, scope: 'workspace'}), 403);
    await ann.call('ai.remove-key', {'workspace-id': w, scope: 'personal'});
    await ann.call('ai.remove-key', {'workspace-id': w, scope: 'workspace'});
    const s = await ann.call('ai.get-settings', {'workspace-id': w});
    assert.equal(s.personal, null);
    assert.equal(s.workspace, null);
    if (serverKey) {
      const n = calls.length;
      assert.equal((await say(ann, 'Hi')).message, 'server key');
      assert.equal(calls[n].url, '/v1/messages');
    } else {
      await rejects(say(ann, 'Hi'), 501, 'ai-no-key');
    }
  });
  stub.close();
});
