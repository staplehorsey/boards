// Task export: GET /api/task-export.fetch answers a board's tasks as a CSV file.
//
//   BOARDS_URL=http://localhost:8697 node tests/server/task-export.mjs
import {assert, boardWrite, join, run, step, transit, user, uuid} from './lib-api.mjs';

await run('task-export', async () => {
  const alice = user('TaskAlice'), bob = user('TaskBob'), eve = user('TaskEve');
  const w = await alice.workspace();
  const aliceId = (await alice.call('account.get-user'))['user-id'];
  await join(alice, w, bob, 'viewer');
  const board = boardWrite({title: 'Sprint, 12 "plan"'});
  const t1 = uuid(), t2 = uuid(), t3 = uuid(), card1 = uuid(), thread = uuid(), reply = uuid();
  const task = (id, title, extra = {}, order = 'a') => ({
    'item-id': id, 'parent-id': board.container, 'item-type': 'task', title,
    data: transit({title, 'archived?': false, order: [order], ...extra})});
  await alice.write(w, [
    board.item,
    {'item-id': board.container, 'parent-id': board.id, 'item-type': 'task-container', title: '', data: transit({})},
    task(t2, 'Second, with comma', {}, 'b'),
    task(t1, '=HYPERLINK("http://x")', {'follower-ids': {'#set': [aliceId]}}, 'a'),
    task(t3, 'Old one', {'archived?': true}, 'c'),
    {'item-id': card1, 'parent-id': board.id, 'item-type': 'object', title: '',
      data: transit({'object-type': ':task', 'task-ref': {'item-id': t2}})},
    {'item-id': thread, 'parent-id': board.id, 'item-type': 'comment', title: '',
      data: transit({'attached-to-id': card1, 'user-id': aliceId, content: [[':p', 'Looks good']], published: 1})},
    {'item-id': reply, 'parent-id': board.id, 'item-type': 'comment', title: '',
      data: transit({'attached-to-id': thread, 'user-id': aliceId, content: [[':p', 'Thanks']], published: 2})},
  ]);
  const url = (extra = '') => `/api/task-export.fetch?workspace-id=${w}&project-id=${board.id}${extra}`;
  const lines = text => text.trimEnd().split('\r\n');

  await step('the tasks come as a CSV file, in the order of the cards', async () => {
    const res = await alice.get(url('&include-comments=false'));
    assert.equal(res.status, 200);
    assert.match(res.headers.get('content-type'), /^text\/csv/);
    assert.match(res.headers.get('content-disposition'), /^attachment; filename="Sprint 12 plan tasks\.csv"$/);
    const rows = lines(await res.text());
    assert.equal(rows[0], 'Title,Status,Assignee,Due date,Tags,Followers,Created,Updated,Link');
    assert.equal(rows.length, 4);
    // A cell that starts like a formula is defused.
    assert.match(rows[1], /^'=HYPERLINK\("http:\/\/x"\)|^"'=HYPERLINK/);
    assert.match(rows[2], /^"Second, with comma",Open,/);
    assert.match(rows[3], /^Old one,Archived,/);
    assert.ok(rows[3].endsWith(`/?item=${t3}`));
  });

  await step('with comments, a last column has each task\'s comments', async () => {
    const text = await (await alice.get(url('&include-comments=true'))).text();
    assert.ok(text.startsWith('Title,Status,Assignee,Due date,Tags,Followers,Created,Updated,Link,Comments\r\n'));
    assert.ok(text.includes(`${alice.email} (`), text);
    assert.match(text, /: Looks good\n[^\n]*: Thanks"/);
  });

  await step('readers may export; strangers and wrong ids may not', async () => {
    assert.equal((await bob.get(url())).status, 200);
    assert.equal((await eve.get(url())).status, 403);
    assert.equal((await alice.get(`/api/task-export.fetch?workspace-id=${w}&project-id=${uuid()}`)).status, 404);
    assert.equal((await alice.get(`/api/task-export.fetch?workspace-id=${uuid()}&project-id=${board.id}`)).status, 404);
  });
});
