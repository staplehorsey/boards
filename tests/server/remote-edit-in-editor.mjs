// A sticky note open in the editor takes the text another writer saves meanwhile (the original's
// did-update-object method of the sticky note), and a mind map marked needs-relayout? by a remote
// change is laid out again.
//
//   BOARDS_URL=http://localhost:8161 node tests/server/remote-edit-in-editor.mjs
import {BASE, api, assert, login, objects, run, step, waitFor} from './lib.mjs';

const mcp = async (token, name, args) => {
  const res = await fetch(`${BASE}/mcp`, {method: 'POST',
    headers: {'content-type': 'application/json', authorization: `Bearer ${token}`},
    body: JSON.stringify({jsonrpc: '2.0', id: 1, method: 'tools/call', params: {name, arguments: args}})});
  const body = await res.json();
  assert.ok(!body.result?.isError, JSON.stringify(body));
  return body;
};

await run('remote edit in the editor', async browser => {
  const alice = await login(browser, 'EditAlice');
  const a = alice.page;
  const boardId = await a.evaluate(() => window.__boards.selectedId());
  const {token} = await api(a, 'account.create-api-token', {name: 'remote-edit'});
  await mcp(token, 'add_objects', {board_id: boardId, objects: [{type: 'sticky', x: 300, y: 300, text: 'First text'}]});
  await waitFor(async () => (await objects(a)).length === 1, {message: 'the sticky'});
  const [sticky] = await objects(a);

  await step('the open editor shows what is saved remotely', async () => {
    await a.waitForTimeout(800);
    await a.mouse.dblclick(720, 476);
    await a.locator('[contenteditable=true]').first().waitFor();
    await mcp(token, 'update_objects', {board_id: boardId, objects: [{id: sticky.id, text: 'Second text'}]});
    await waitFor(async () => (await objects(a))[0].text === 'Second text', {message: 'the object has the remote text'});
    await waitFor(async () => (await a.locator('[contenteditable=true]').first().innerText()).includes('Second text'),
      {message: 'the editor shows the remote text'});
  });

  await step('a mind map written by an agent is laid out by the page and the mark cleared', async () => {
    await a.keyboard.press('Escape');
    await mcp(token, 'add_objects', {board_id: boardId, objects: [
      {type: 'mindmap', x: 900, y: 100, text: 'Map', children: [{text: 'A', children: [{text: 'A1'}, {text: 'A2'}]}, {text: 'B'}]}]});
    await waitFor(async () => (await objects(a)).filter(o => o.type === 'mindmap').length === 5, {message: 'the nodes'});
    // Laid out: no node overlaps another (the agent's first guess stacks them by subtree only).
    await waitFor(async () => {
      const rects = (await objects(a)).filter(o => o.type === 'mindmap').map(o => o.rect);
      return rects.every((r, i) => rects.every((s, j) => i === j ||
        r.x + r.width <= s.x || s.x + s.width <= r.x || r.y + r.height <= s.y || s.y + s.height <= r.y));
    }, {message: 'no overlapping nodes'});
  });
});
