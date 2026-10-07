// Task fields: the server gives the task container of a board it makes the
// default config of the original's server (a Status with six options, and the
// person fields Lead and Member), and the task export names a task's status
// from it.
//
//   BOARDS_URL=http://localhost:8697 node tests/server/task-fields.mjs
import {BASE, assert, boardWrite, run, step, transit, user, uuid} from './lib-api.mjs';

const STATUS = '6249b236-8200-49e9-ace8-482195362bd0';
const LEAD = '67b6d8fd-b431-4753-a567-e85a6438fe99';
const MEMBER = '95f49438-78fe-4830-90ff-5341201ee47d';
const DONE = '9661fe55-235e-4e9f-b096-64344584cd52';
const OPTIONS = ['Early ideas', 'Being written', 'Ready to build', 'Active', 'Done', 'Cancelled'];

await run('task-fields', async () => {
  const alice = user('FieldsAlice');
  const w = await alice.workspace();
  const {token} = await alice.call('account.create-api-token', {name: 'fields'});
  let rpc = 0;
  const tool = async (name, args) => {
    const res = await fetch(`${BASE}/mcp`, {method: 'POST',
      headers: {'content-type': 'application/json', authorization: `Bearer ${token}`},
      body: JSON.stringify({jsonrpc: '2.0', id: ++rpc, method: 'tools/call', params: {name, arguments: args}})});
    const r = (await res.json()).result;
    assert.ok(!r.isError, `${name}: ${r.content?.[0]?.text}`);
    return r.structuredContent;
  };

  let container;
  await step('a board the server makes has a task container with the default fields config', async () => {
    const {id} = await tool('create_board', {workspace_id: w, title: 'With fields'});
    const kids = await alice.call('items.list', {'parent-id': id});
    container = kids.find(i => i['item-type'] === 'task-container');
    assert.ok(container, 'a task container');
    const text = typeof container.data === 'string' ? container.data : JSON.stringify(container.data);
    for (const label of [...OPTIONS, 'Status', 'Lead', 'Member']) assert.ok(text.includes(label), `the config has ${label}`);
    for (const id of [STATUS, LEAD, MEMBER]) assert.ok(text.includes(id), `the config has the field ${id}`);
    for (const state of ['unstarted', 'started', 'done']) assert.ok(text.includes(state), state);
  });

  await step('the export names a task\'s status from the config: the default one, or the option it holds', async () => {
    const board = boardWrite({title: 'Export fields'});
    // A task keeps its values under :fields, by field id (a uuid) -> option id.
    const task = (title, order, value) =>
      `["^ ","~:title","${title}","~:archived?",false,"~:order",["${order}"]${value ? `,"~:fields",["^ ","~u${STATUS}","~u${value}"]` : ''}]`;
    const config = container.data;
    const t1 = uuid(), t2 = uuid();
    await alice.write(w, [
      board.item,
      {'item-id': board.container, 'parent-id': board.id, 'item-type': 'task-container', title: '', data: config},
      {'item-id': t1, 'parent-id': board.container, 'item-type': 'task', title: 'First', data: task('First', 'a')},
      {'item-id': t2, 'parent-id': board.container, 'item-type': 'task', title: 'Second', data: task('Second', 'b', DONE)},
    ]);
    const res = await alice.get(`/api/task-export.fetch?workspace-id=${w}&project-id=${board.id}`);
    assert.equal(res.status, 200);
    const rows = (await res.text()).trimEnd().split('\r\n');
    assert.match(rows[1], /^First,Early ideas,/, rows[1]);
    assert.match(rows[2], /^Second,Done,/, rows[2]);
  });

  await step('a board without a config exports the old statuses', async () => {
    const board = boardWrite({title: 'Plain'});
    const t = uuid();
    await alice.write(w, [
      board.item,
      {'item-id': board.container, 'parent-id': board.id, 'item-type': 'task-container', title: '', data: transit({})},
      {'item-id': t, 'parent-id': board.container, 'item-type': 'task', title: 'Plain task', data: transit({title: 'Plain task', 'archived?': false, order: ['a']})},
    ]);
    const res = await alice.get(`/api/task-export.fetch?workspace-id=${w}&project-id=${board.id}`);
    assert.match((await res.text()).split('\r\n')[1], /^Plain task,Open,/);
  });
});
