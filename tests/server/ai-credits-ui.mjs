// Out of AI credits in the chat panel: with billing on, a workspace that
// used its credits gets the original's message (lhg), "You’ve used all of
// your AI credits.", with Buy more credits and the other AI tools.
//
//   AI_STUB_PORT=8851 BOARDS_URL=http://localhost:8854 node tests/server/ai-credits-ui.mjs
//   (a server with BILLING=on, ANTHROPIC_API_KEY=test-key, ANTHROPIC_BASE_URL at the stub)
import http from 'node:http';
import {api, assert, login, run, step} from './lib.mjs';

const stubPort = Number(process.env.AI_STUB_PORT || 0);
if (!stubPort) { console.log('skipped: set AI_STUB_PORT (and run the server against the stub)'); process.exit(0); }
const stub = http.createServer((req, res) => {
  req.resume();
  req.on('end', () => {
    res.setHeader('content-type', 'application/json');
    res.end(JSON.stringify({content: [{type: 'text', text: 'ok'}], stop_reason: 'end_turn', usage: {input_tokens: 10, output_tokens: 2}}));
  });
}).listen(stubPort);

await run('AI credits UI', async browser => {
  const {page} = await login(browser, 'CreditsUiAnn');
  const w = await page.evaluate(() => window.__boards.workspaceId());
  if (!(await api(page, 'workspace.get-plan-info', {'workspace-id': w})).billing) {
    console.log('skipped: needs a server with BILLING=on');
    stub.close();
    return;
  }

  await step('a workspace out of credits shows the original\'s message, with Buy more credits', async () => {
    // Whatever the plan's allowance (the trial's 25, Free's 5), used up.
    const {allowance} = await api(page, 'workspace.get-ai-credits', {'workspace-id': w});
    for (let i = 0; i < allowance; i++) await api(page, 'ai.chat', {'workspace-id': w, messages: [{role: 'user', content: `Hi ${i}`}]});
    assert.equal((await api(page, 'ai.usage', {'workspace-id': w}))['credits-left'], 0);
    await page.keyboard.press('Control+.');
    const input = page.locator('[data-wc="ai-chat-input"]');
    await input.fill('One more please');
    await input.press('Enter');
    const block = page.locator('[data-wc="ai-credits-exhausted"]');
    await block.getByText('You’ve used all of your AI credits.').waitFor();
    await block.getByRole('button', {name: 'Buy more credits'}).waitFor();
    assert.match(await block.innerText(), /Use Boards with Claude, ChatGPT or other AI tools/);
    await block.getByRole('link', {name: 'AI tools'}).click();
    await page.getByRole('dialog', {name: 'Workspace settings'}).getByText('MCP URL', {exact: true}).waitFor();
  });
  stub.close();
});
