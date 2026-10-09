// The agent's entry points (original: Fgg, "Ask agent..."): the folder's
// "+ Ask agent" button ("Visualize ideas quickly with AI"), Ask agent... in the
// create-new modal (key a) and in a tabbed folder's add-page menu ("Ask agent
// to add page"). Each opens a new chat whose new files go in that folder: the
// model is told, and what it makes lands there. The Messages API is a stub.
//
//   AI_STUB_PORT=8698 BOARDS_URL=http://localhost:8697 node tests/server/ai-agent-entry-ui.mjs
import http from 'node:http';
import {api, assert, login, run, step, waitFor} from './lib.mjs';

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

const text = t => () => ({stop_reason: 'end_turn', content: [{type: 'text', text: t}]});

await run('agent entry points', async browser => {
  const {page} = await login(browser, 'EntryAlice');
  const panel = page.locator('[data-wc="ai-sidebar"]');
  const input = page.locator('[data-wc="ai-chat-input"]');
  const context = page.locator('[data-wc="ai-create-context"]');
  const workspaceId = await page.evaluate(() => window.__boards.workspaceId());
  const myBoards = () => page.locator('[id^=navbar]').getByRole('link', {name: 'Private', exact: true}).first().click();

  await step('"+ Ask agent" in a folder opens a new chat that makes things there', async () => {
    await myBoards();
    const button = page.getByRole('button', {name: '+ Ask agent'});
    await button.waitFor();
    await button.hover();
    await page.getByText('Visualize ideas quickly with AI').waitFor();
    await button.click();
    await panel.waitFor();
    await page.locator('[data-wc="ai-chat-composer"][data-highlighted="true"]').waitFor();
    assert.match(await context.innerText(), /^New files go in /);
    await page.waitForFunction(() => document.activeElement?.dataset?.wc === 'ai-chat-input');
    let parent;
    script = [call => {
      const system = [].concat(call.system).map(b => b.text ?? b).join('\n');
      const m = system.match(/from the folder ([0-9a-f-]{36})/);
      assert.ok(m, system);
      parent = m[1];
      return {stop_reason: 'tool_use', content: [{type: 'tool_use', id: 'tu_1', name: 'create_board',
        input: {workspace_id: workspaceId, parent_id: parent, title: 'Agent board'}}]};
    }, text('Made a board.')];
    await input.fill('Make a board for ideas');
    await input.press('Enter');
    await page.getByText('Made a board.').waitFor();
    const children = await api(page, 'items.list', {'parent-id': parent});
    assert.ok(children.some(i => i.title === 'Agent board'), 'the board is in the folder');
    // The highlight fades.
    await page.locator('[data-wc="ai-chat-composer"][data-highlighted="true"]').waitFor({state: 'detached'});
  });

  await step('Ask agent... in the create-new modal (a)', async () => {
    await page.locator('[data-wc="ai-chat-close"]').click();
    await panel.waitFor({state: 'detached'});
    await page.locator('[data-wc=create-new]').first().click();
    await page.getByText('Ask agent...').waitFor();
    await page.keyboard.press('a');
    await panel.waitFor();
    await context.waitFor();
    assert.equal(await page.locator('[data-wc="ai-message-user"]').count(), 0, 'a new chat');
    // The context goes with the chat: New chat clears it.
    await context.getByRole('button', {name: 'Remove'}).click();
    await context.waitFor({state: 'detached'});
    script = [call => { assert.doesNotMatch([].concat(call.system).map(b => b.text ?? b).join('\n'), /from the folder/); return text('Hi.')(); }];
    await input.fill('Hello');
    await input.press('Enter');
    await page.getByText('Hi.').waitFor();
    await page.locator('[data-wc="ai-chat-close"]').click();
  });

  await step('a tabbed folder\'s + offers Board, Doc, Ask agent..., From template and Folder', async () => {
    await myBoards();
    await page.getByRole('button', {name: '+ New tabbed folder'}).click();
    const add = page.locator('[data-wc=multipage-add-page]');
    await add.waitFor();
    const tabs = page.locator('[data-wc=multipage-tab]');
    const menu = page.locator('[data-wc=multipage-new-tab]');
    const before = await tabs.count();
    await add.click();
    await menu.waitFor();
    assert.deepEqual((await menu.getByRole('menuitem').allInnerTexts()).map(s => s.trim()),
      ['Board', 'Doc', 'Ask agent...', 'From template', 'Folder']);
    await menu.getByText('Board', {exact: true}).click();
    await waitFor(async () => (await tabs.count()) === before + 1, {message: 'a board page'});
    // A folder is a page too.
    await add.click();
    await menu.getByText('Folder', {exact: true}).click();
    await waitFor(async () => (await tabs.count()) === before + 2, {message: 'a folder page'});
    await add.click();
    await menu.getByText('From template', {exact: true}).click();
    await page.locator('[data-wc=template-browser-modal]').waitFor();
    await page.keyboard.press('Escape');
    await add.click();
    await menu.getByText('Ask agent...').click();
    await panel.waitFor();
    await context.waitFor();
  });
});
stub.close();
