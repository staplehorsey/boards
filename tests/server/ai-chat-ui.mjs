// The AI chat sidebar: defmod-. opens it, a question goes to the agent (the
// Messages API is a stub, as in tests/server/ai-chat.mjs), the tool calls it
// makes edit the open board, and the conversation is kept per workspace.
//
//   AI_STUB_PORT=8698 BOARDS_URL=http://localhost:8697 node tests/server/ai-chat-ui.mjs
import http from 'node:http';
import {assert, login, run, step, waitFor} from './lib.mjs';

const stubPort = Number(process.env.AI_STUB_PORT || 0);
if (!stubPort) { console.log('skipped: set AI_STUB_PORT (and run the server against the stub)'); process.exit(0); }

const calls = [];
let script = [];
const stub = http.createServer((req, res) => {
  let body = '';
  req.on('data', c => { body += c; });
  req.on('end', () => {
    calls.push(JSON.parse(body));
    const answer = script.length ? script.shift()(calls.at(-1)) : {content: [{type: 'text', text: 'ok'}], stop_reason: 'end_turn'};
    res.statusCode = answer.status || 200;
    res.setHeader('content-type', 'application/json');
    res.end(JSON.stringify(answer));
  });
}).listen(stubPort);

await run('AI chat UI', async browser => {
  const alice = await login(browser, 'ChatUiAlice');
  const {page} = alice;
  const panel = page.locator('[data-wc="ai-sidebar"]');
  const input = page.locator('[data-wc="ai-chat-input"]');
  const boardId = await page.evaluate(() => window.__boards.selectedId());

  await step('the sidebar is closed until defmod-. opens it, with examples to ask', async () => {
    assert.equal(await panel.count(), 0);
    await page.keyboard.press('Control+.');
    await panel.waitFor();
    await page.locator('[data-wc="ai-chat-empty"]').waitFor();
    assert.equal(await page.locator('[data-wc="ai-chat-title"]').innerText(), 'New chat');
    assert.equal(await page.locator('[data-wc="ai-starter-prompts"] button').count(), 5);
  });

  await step('a question runs the agent: its tool call adds a sticky to the board, live', async () => {
    script = [
      () => ({stop_reason: 'tool_use', content: [{type: 'text', text: 'Adding it.'},
        {type: 'tool_use', id: 'tu_1', name: 'add_objects',
          input: {board_id: boardId, objects: [{type: 'sticky', x: 200, y: 200, text: 'Agent note'}]}}]}),
      () => ({stop_reason: 'end_turn', content: [{type: 'text', text: 'I added a sticky note.'}]}),
    ];
    await input.fill('Add a sticky that says Agent note');
    await input.press('Enter');
    await page.locator('[data-wc="ai-message-user"]').getByText('Add a sticky that says Agent note').waitFor();
    await page.locator('[data-wc="ai-message-agent"]').getByText('I added a sticky note.').waitFor();
    await waitFor(async () => (await page.evaluate(() => window.__boards.objects())).some(o => o.text === 'Agent note'), {message: 'the sticky on the board'});
    assert.equal(await page.locator('[data-wc="ai-tool-call"]').count(), 1);
    assert.match(await page.locator('[data-wc="ai-tool-call"]').innerText(), /Used add_objects/);
    await page.locator('[data-wc="ai-tool-call"] button').click();
    await page.locator('[data-wc="ai-tool-call"]').getByText('Arguments').waitFor();
    assert.match(await page.locator('[data-wc="ai-tool-call"]').innerText(), /Arguments[\s\S]*Agent note/);
    assert.equal(await page.locator('[data-wc="ai-chat-title"]').innerText(), 'Add a sticky that says Agent note');
    // The agent was told which board is open.
    assert.match([].concat(calls[0].system).map(b => b.text ?? b).join('\n'), new RegExp(boardId));
  });

  await step('the conversation goes along with the next question', async () => {
    script = [() => ({stop_reason: 'end_turn', content: [{type: 'text', text: 'Two notes now.'}]})];
    await input.fill('And another');
    await page.locator('[data-wc="ai-chat-send"]').click();
    await page.locator('[data-wc="ai-message-agent"]').getByText('Two notes now.').waitFor();
    assert.deepEqual(calls.at(-1).messages.map(m => m.role), ['user', 'assistant', 'user']);
    assert.equal(calls.at(-1).messages[2].content, 'And another');
  });

  await step('a failing service shows as an error message', async () => {
    script = [() => ({status: 500, error: 'boom'})];
    await input.fill('Anything');
    await input.press('Enter');
    await page.locator('[data-wc="ai-message-agent"]').getByText(/The AI service refused the request/).waitFor();
  });

  await step('the chat is kept across a reload, and New chat starts over', async () => {
    await page.reload();
    await page.waitForFunction(() => window.__boards?.connected());
    await page.keyboard.press('Control+.');
    await panel.waitFor();
    await page.locator('[data-wc="ai-message-user"]').getByText('Add a sticky that says Agent note').waitFor();
    await page.locator('[data-wc="ai-chat-new"]').click();
    await page.locator('[data-wc="ai-chat-empty"]').waitFor();
    assert.equal(await page.locator('[data-wc="ai-message-user"]').count(), 0);
  });

  await step('starter prompts hide and come back; Escape closes the chat', async () => {
    await page.getByRole('button', {name: 'Hide examples'}).click();
    await page.getByRole('button', {name: 'Un-hide starter prompts'}).click();
    await page.locator('[data-wc="ai-starter-prompts"]').waitFor();
    await input.focus();
    await page.keyboard.press('Escape');
    await panel.waitFor({state: 'detached'});
    await page.keyboard.press('Control+.');
    await panel.waitFor();
    await page.locator('[data-wc="ai-chat-close"]').click();
    await panel.waitFor({state: 'detached'});
  });
});
stub.close();
