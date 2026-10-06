// Task tags: tags are items of the board's task container that tasks name in
// :tag-ids; the server stores them like any item, and lists them with the tasks.
//
//   BOARDS_URL=http://localhost:8697 node tests/server/task-tags.mjs
import {assert, boardWrite, join, run, step, transit, user, uuid} from './lib-api.mjs';

await run('task-tags', async () => {
  const alice = user('TagAlice'), bob = user('TagBob');
  const w = await alice.workspace();
  await join(alice, w, bob, 'viewer');
  const board = boardWrite({title: 'Tags'});
  const tag = uuid(), task = uuid();
  const container = {'item-id': board.container, 'parent-id': board.id, 'item-type': 'task-container', title: '', data: transit({})};

  await step('a tag is an item of the task container, and a task names it', async () => {
    await alice.write(w, [
      board.item, container,
      {'item-id': tag, 'parent-id': board.container, 'item-type': 'tag', title: 'bug', data: transit({label: 'bug'})},
      {'item-id': task, 'parent-id': board.container, 'item-type': 'task', title: 'Fix it',
        data: transit({title: 'Fix it', 'tag-ids': [tag], order: ['a']})},
    ]);
    const listed = await alice.call('items.list', {'parent-id': board.container});
    const types = listed.map(i => i['item-type']).sort();
    assert.deepEqual(types, ['tag', 'task']);
  });

  await step('the export lists the task\'s tags', async () => {
    const res = await alice.get(`/api/task-export.fetch?workspace-id=${w}&project-id=${board.id}`);
    assert.equal(res.status, 200);
    assert.ok((await res.text()).includes(tag));
  });

  await step('a viewer may not make tags', async () => {
    let status;
    try {
      await bob.write(w, [{'item-id': uuid(), 'parent-id': board.container, 'item-type': 'tag', title: 'nope', data: transit({label: 'nope'})}]);
    } catch (e) { status = e.status; }
    assert.ok(status === 403 || status === 400, `status ${status}`);
  });
});
