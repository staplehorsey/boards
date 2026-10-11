// Task export from the board's menu: "Export tasks" > Tasks / Tasks with
// comments download the board's tasks as CSV files.
//
//   BOARDS_URL=http://localhost:8697 node tests/server/task-export-ui.mjs
import {assert, login, run, step, waitFor} from './lib.mjs';

await run('task export UI', async browser => {
  const alice = await login(browser, 'TaskUiAlice');
  const {page} = alice;
  const post = (action, params) => page.evaluate(async ([action, params]) => {
    const r = await fetch(`/api/${action}`, {method: 'POST', headers: {'content-type': 'application/json'}, body: JSON.stringify({params})});
    return r.json();
  }, [action, params]);

  await step('an agent adds two cards to the open board', async () => {
    const w = await page.evaluate(() => window.__boards.workspaceId());
    const boardId = await page.evaluate(() => window.__boards.selectedId());
    const {token} = await post('account.create-api-token', {name: 'export test', 'workspace-id': w});
    const res = await page.evaluate(async ([token, boardId]) => {
      const r = await fetch('/mcp', {method: 'POST', headers: {'content-type': 'application/json', authorization: `Bearer ${token}`},
        body: JSON.stringify({jsonrpc: '2.0', id: 1, method: 'tools/call', params: {name: 'add_objects', arguments: {
          board_id: boardId, objects: [{type: 'card', x: 100, y: 100, title: 'Write the spec'}, {type: 'card', x: 400, y: 100, title: 'Ship, then rest'}]}}})});
      return r.json();
    }, [token, boardId]);
    assert.ok(!res.result.isError, JSON.stringify(res));
    await waitFor(async () => (await page.evaluate(() => window.__boards.objects())).filter(o => o.type === 'task').length === 2, {message: 'two cards'});
  });

  const download = async (item) => {
    await page.getByRole('button', {name: 'More', exact: true}).first().click();
    await page.getByRole('menuitem', {name: 'Export tasks'}).hover();
    const [dl] = await Promise.all([page.waitForEvent('download'), page.getByRole('menuitem', {name: item, exact: true}).click()]);
    const stream = await dl.createReadStream();
    let text = '';
    for await (const chunk of stream) text += chunk;
    return {name: dl.suggestedFilename(), text};
  };

  await step('Tasks downloads a CSV with a row per card', async () => {
    const {name, text} = await download('Tasks');
    assert.match(name, /tasks\.csv$/);
    const lines = text.trimEnd().split('\r\n');
    assert.equal(lines[0], 'Title,Status,Assignee,Due date,Tags,Followers,Created,Updated,Link');
    assert.equal(lines.length, 3);
    assert.ok(lines.some(l => l.startsWith('Write the spec,Early ideas,')), text);
    assert.ok(lines.some(l => l.startsWith('"Ship, then rest",Early ideas,')), text);
  });

  await step('Tasks with comments adds the Comments column', async () => {
    const {text} = await download('Tasks with comments');
    assert.ok(text.startsWith('Title,Status,Assignee,Due date,Tags,Followers,Created,Updated,Link,Comments\r\n'), text);
  });
});
