// AI usage and the credit meter (server/src/ai_usage.rs): every request to
// the model is recorded with its tokens (cache reads and writes too); a turn
// costs its model's credits once (Sonnet 1, Opus 2, Haiku 0.5), however many
// rounds of tools it takes; `ai.usage` answers the month's use. With billing
// on, a workspace that used its allowance gets 402
// `ai-credits-exhausted`; with billing off nothing is metered.
//
//   AI_STUB_PORT=8851 BOARDS_URL=http://localhost:8850 node tests/server/ai-usage.mjs
//   (the server with ANTHROPIC_API_KEY=test-key, ANTHROPIC_BASE_URL=http://127.0.0.1:8851;
//   BILLING=on for the meter's limit)
import http from 'node:http';
import {assert, boardWrite, rejects, run, step, user} from './lib-api.mjs';

const stubPort = Number(process.env.AI_STUB_PORT || 0);
if (!stubPort) { console.log('skipped: set AI_STUB_PORT (and run the server against the stub)'); process.exit(0); }

const usage = {input_tokens: 40, output_tokens: 12, cache_read_input_tokens: 3000, cache_creation_input_tokens: 500};
let script = [];
const stub = http.createServer((req, res) => {
  let body = '';
  req.on('data', c => { body += c; });
  req.on('end', () => {
    const answer = script.length ? script.shift()(JSON.parse(body))
      : {content: [{type: 'text', text: 'ok'}], stop_reason: 'end_turn', usage};
    res.setHeader('content-type', 'application/json');
    res.end(JSON.stringify(answer));
  });
}).listen(stubPort);

await run('ai usage', async () => {
  const ann = user('UsageAnn'), bob = user('UsageBob');
  const w = await ann.workspace();
  const board = boardWrite({title: 'Usage board'});
  await ann.write(w, [board.item]);
  const say = (text, extra = {}) => ann.call('ai.chat', {'workspace-id': w, messages: [{role: 'user', content: text}], ...extra});
  const billing = (await ann.call('workspace.get-plan-info', {'workspace-id': w})).billing;

  await step('a turn is recorded with its tokens, and costs its model\'s credits once', async () => {
    // Two rounds (a tool, then the answer): one Sonnet turn.
    script = [
      () => ({stop_reason: 'tool_use', usage, content: [{type: 'tool_use', id: 'tu_1', name: 'get_board', input: {board_id: board.id}}]}),
      () => ({stop_reason: 'end_turn', usage, content: [{type: 'text', text: 'It is empty.'}]}),
    ];
    await say('What is on the board?', {'board-id': board.id});
    let u = await ann.call('ai.usage', {'workspace-id': w});
    assert.equal(u['credits-used'], 1);
    assert.equal(u.mine, 1);
    const sonnet = u['by-model'].find(m => m.model === 'claude-sonnet-5-5');
    assert.deepEqual([sonnet.requests, sonnet['input-tokens'], sonnet['output-tokens'], sonnet['cache-read-tokens'], sonnet['cache-write-tokens']],
      [2, 80, 24, 6000, 1000]);
    // Opus costs 2, Haiku 0.5.
    await say('Hello', {model: 'claude-opus-5-5'});
    await say('Hello', {model: 'claude-haiku-4-5'});
    u = await ann.call('ai.usage', {'workspace-id': w});
    assert.equal(u['credits-used'], 3.5);
    assert.ok(u['period-start'].endsWith('-01T00:00:00+00:00'), u['period-start']);
    assert.equal(u.metered, billing);
  });

  await step('generating ideas is a turn too', async () => {
    script = [() => ({content: [{type: 'text', text: '["One", "Two"]'}], usage})];
    await ann.call('ai.generate-ideas', {'workspace-id': w, topic: 'Plans', count: 2});
    assert.equal((await ann.call('ai.usage', {'workspace-id': w}))['credits-used'], 4.5);
  });

  await step('only members see a workspace\'s usage', async () => {
    await bob.call('account.get-user');
    await rejects(bob.call('ai.usage', {'workspace-id': w}), 403);
  });

  await step(billing ? 'with billing on, the allowance runs out: 402 ai-credits-exhausted'
                     : 'with billing off nothing is metered', async () => {
    const u = await ann.call('ai.usage', {'workspace-id': w});
    if (!billing) {
      assert.equal(u['credits-left'], null);
      for (let i = 0; i < 3; i++) await say('More');
      return;
    }
    // The plan's allowance (the trial's 25, Free's 5) less the 4.5 used: Sonnet
    // turns until none is left (with 0.5 left a turn still goes ahead).
    assert.equal(u['credits-left'], u.allowance - 4.5);
    for (let left = u['credits-left']; left > 0; left -= 1) await say('One more');
    const e = await rejects(say('And another'), 402, 'ai-credits-exhausted');
    assert.equal(e.body.message, 'AI credits are exhausted for this workspace.');
    await rejects(ann.call('ai.generate-ideas', {'workspace-id': w, topic: 'Plans'}), 402, 'ai-credits-exhausted');
    // A saved chat's turn isn't kept when it is refused.
    const chatId = crypto.randomUUID();
    await rejects(ann.call('ai.chat', {'workspace-id': w, 'chat-id': chatId, text: 'Hi'}), 402);
    await rejects(ann.call('ai.get-chat', {'chat-id': chatId}), 404);
  });
  stub.close();
});
