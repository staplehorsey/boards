// AI "generate ideas". Without ANTHROPIC_API_KEY the server answers 501
// ai-disabled and the context bar's sparkles button stays off. With a key the
// button writes mind map nodes from the selected node's text, through the
// Messages API (here a stub, started when AI_STUB_PORT is set; the server then
// needs ANTHROPIC_API_KEY=test-key and ANTHROPIC_BASE_URL=http://127.0.0.1:<port>).
//
//   node tests/server/ai.mjs                         (a server without a key)
//   AI_STUB_PORT=38297 node tests/server/ai.mjs      (a server with the stub's)
import http from 'node:http';
import {api, assert, login, objects, run, step, tool, waitFor} from './lib.mjs';

const stubPort = process.env.AI_STUB_PORT;
const calls = [];
const stub = stubPort && http.createServer((req, res) => {
  let body = '';
  req.on('data', c => { body += c; });
  req.on('end', () => {
    calls.push({url: req.url, key: req.headers['x-api-key'], version: req.headers['anthropic-version'], body: JSON.parse(body)});
    res.setHeader('content-type', 'application/json');
    res.end(JSON.stringify({content: [{type: 'text', text: '["Pick a date", "Invite the team", "Draft the announcement", "Book a room", "Plan the demo"]'}]}));
  });
}).listen(Number(stubPort));

await run('ai', async browser => {
  const alice = await login(browser, 'Alice');
  const {page} = alice;
  const workspaceId = await page.evaluate(() => window.__boards.workspaceId());
  const user = await api(page, 'account.get-user');

  if (!stub) {
    await step('without a key the server says so (people may still bring their own: ai-byo.mjs)', async () => {
      assert.equal(user['ai-server-key?'], false);
      await assert.rejects(api(page, 'ai.generate-ideas', {'workspace-id': workspaceId, topic: 'Launch'}), /501/);
    });
    return;
  }

  await step('with a key the user is told, and ideas come from the Messages API', async () => {
    assert.equal(user['ai?'], true);
    const out = await api(page, 'ai.generate-ideas', {'workspace-id': workspaceId, topic: 'Launch plan', existing: ['Old idea'], count: 3});
    assert.deepEqual(out.ideas, ['Pick a date', 'Invite the team', 'Draft the announcement']);
    const call = calls.at(-1);
    assert.equal(call.url, '/v1/messages');
    assert.equal(call.key, 'test-key');
    assert.equal(call.body.model, 'claude-sonnet-5-5');
    assert.match(call.body.messages[0].content, /Launch plan/);
    assert.match(call.body.messages[0].content, /Old idea/);
    await assert.rejects(api(page, 'ai.generate-ideas', {'workspace-id': workspaceId, topic: '   '}), /400/);
  });

  await step('the sparkles button adds nodes under the selected mind map node', async () => {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.locator('[aria-label="Mind map"]').first().click().catch(() => tool(page, 'Mind map'));
    await page.mouse.click(600, 400);
    await page.waitForTimeout(500);
    await page.keyboard.type('Launch plan');
    await page.keyboard.press('Escape');
    await waitFor(async () => (await objects(page)).some(o => o.text === 'Launch plan'), {message: 'the root node'});
    await page.locator('[data-wc="generate-ideas"]').click();
    await waitFor(async () => (await objects(page)).filter(o => !o.deleted).length === 6, {message: 'five new nodes'});
    const texts = (await objects(page)).map(o => o.text);
    assert.ok(texts.includes('Book a room'), texts.join('|'));
    assert.ok(calls.at(-1).body.messages[0].content.includes('Launch plan'));
  });
});
stub?.close();
