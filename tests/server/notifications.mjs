// Comments, mentions and notifications: a comment that mentions a person (or a
// team) tells them, a reply tells the people of the thread, a task assigned to
// a person tells them; the inbox lists, marks read and deletes them. A
// commenter (workspace role) comments and nothing else. `items.comments.recipients`
// and `items.list-mention-suggestions` say who can be mentioned.
//
//   BOARDS_URL=http://localhost:8597 node tests/server/notifications.mjs
import {api, assert, login, run, step, waitFor} from './lib.mjs';

// Transit JSON of a value: strings starting with ":" are keywords, `uuid(…)` is
// a UUID, `set([…])` a set, objects maps and arrays vectors.
const U = Symbol('uuid');
const uuid = id => ({[U]: id});
const set = items => ({set: items});
const enc = v => {
  if (v === null || v === undefined) return null;
  if (typeof v === 'string') return v.startsWith(':') ? `~${v}` : v;
  if (v[U]) return `~u${v[U]}`;
  if (v.set) return ['~#set', v.set.map(enc)];
  if (Array.isArray(v)) return v.map(enc);
  if (typeof v === 'object') return ['^ ', ...Object.entries(v).flatMap(([k, x]) => [`~:${k}`, enc(x)])];
  return v;
};
const transit = v => JSON.stringify(enc(v));

const write = (page, workspaceId, items) =>
  api(page, 'items.sync', {'workspace-id': workspaceId, since: 0,
    items: items.map(i => ({'deleted': false, title: '', ...i, data: transit(i.data)}))});

const text = (id, board, userId, attachedTo, blocks) => ({
  'item-id': id, 'parent-id': board, 'item-type': 'comment',
  data: {content: blocks, 'user-id': uuid(userId), 'attached-to-id': uuid(attachedTo)}});
// A comment on a part of a sequence diagram is attached to the pair [diagram part].
const partText = (id, board, userId, diagram, part, blocks) => ({
  'item-id': id, 'parent-id': board, 'item-type': 'comment',
  data: {content: blocks, 'user-id': uuid(userId), 'attached-to-id': [uuid(diagram), uuid(part)]}});
const mention = (userId, name) => [':ref', {'user-id': uuid(userId)}, name];

await run('notifications', async browser => {
  const alice = await login(browser, 'Alice');
  const workspaceId = await alice.page.evaluate(() => window.__boards.workspaceId());
  const boardId = await alice.page.evaluate(() => window.__boards.selectedId());
  const me = async page => (await api(page, 'account.get-user'))['user-id'];
  const aliceId = await me(alice.page);
  const join = async (name, role) => {
    const {['invite-url']: url} = await api(alice.page, 'workspace.invite', {'workspace-id': workspaceId, email: `${name.toLowerCase()}-${Date.now()}@test.dev`, role});
    const user = await login(browser, name, new URL(url).pathname);
    user.id = await me(user.page);
    return user;
  };
  const bob = await join('Bob', 'member');
  const carol = await join('Carol', 'commenter');
  const dave = await join('Dave', 'viewer');
  const list = async (user, params = {}) => api(user.page, 'notifications.list', {'workspace-id': workspaceId, ...params});
  const objectId = crypto.randomUUID();

  await step('a comment that mentions Bob tells Bob and nobody else', async () => {
    const root = crypto.randomUUID();
    await write(alice.page, workspaceId, [text(root, boardId, aliceId, objectId, [[':p', 'Hi ', mention(bob.id, '@Bob'), ' please look']])]);
    const bobs = await waitFor(async () => { const l = await list(bob); return l.notifications.length ? l : null; }, {message: 'Bob told'});
    assert.equal(bobs['unread-count'], 1);
    const n = bobs.notifications[0];
    assert.equal(n['notification-reason'], 'mention');
    assert.equal(n.actors[0]['user-id'], aliceId);
    assert.equal(n.actors[0].name, 'Alice');
    assert.equal(n['comment-id'], root);
    assert.equal(n['thread-id'], root);
    assert.equal(n['board-id'], boardId);
    assert.match(n.excerpt, /Hi @Bob please look/);
    assert.equal(n.read, false);
    assert.equal((await list(alice)).notifications.length, 0, 'not the author');
    assert.equal((await list(carol)).notifications.length, 0);
    globalThis.root = root;
  });

  await step('a reply tells the people of the thread, once', async () => {
    const root = globalThis.root;
    await write(bob.page, workspaceId, [text(crypto.randomUUID(), boardId, bob.id, root, [[':p', 'On it']])]);
    const alices = await waitFor(async () => { const l = await list(alice); return l.notifications.length ? l : null; }, {message: 'Alice told'});
    assert.equal(alices.notifications[0]['notification-reason'], 'reply');
    assert.equal(alices.notifications[0].actors[0]['user-id'], bob.id);
    assert.equal(alices.notifications[0]['thread-id'], root);
    // Writing the same comment again (a sync resend) tells no one twice.
    const again = crypto.randomUUID();
    const item = text(again, boardId, bob.id, root, [[':p', 'Twice']]);
    await write(bob.page, workspaceId, [item]);
    await write(bob.page, workspaceId, [item]);
    await waitFor(async () => (await list(alice)).notifications.length === 2, {message: 'two replies'});
    await new Promise(r => setTimeout(r, 300));
    assert.equal((await list(alice)).notifications.length, 2);
    assert.equal((await list(bob)).notifications.length, 1, 'Bob does not hear of his own replies');
  });

  await step('editing a comment to add a mention tells the new person only', async () => {
    const id = crypto.randomUUID();
    await write(alice.page, workspaceId, [text(id, boardId, aliceId, objectId, [[':p', 'Draft ', mention(bob.id, '@Bob')]])]);
    await waitFor(async () => (await list(bob)).notifications.length === 2, {message: 'Bob told of the new comment'});
    await write(alice.page, workspaceId, [text(id, boardId, aliceId, objectId, [[':p', 'Draft ', mention(bob.id, '@Bob'), ' ', mention(dave.id, '@Dave')]])]);
    await waitFor(async () => (await list(dave)).notifications.length === 1, {message: 'Dave told'});
    assert.equal((await list(bob)).notifications.length, 2, 'Bob is not told again');
  });

  await step('a team mention tells the team’s members', async () => {
    const {['team-id']: team} = await api(alice.page, 'team.create', {'workspace-id': workspaceId, name: 'Designers'});
    await api(alice.page, 'team.add-members', {'team-id': team, 'user-ids': [carol.id]});
    await write(alice.page, workspaceId, [text(crypto.randomUUID(), boardId, aliceId, objectId, [[':p', mention(carol.id, '@Carol'), ' ', [':ref', {'team-id': uuid(team)}, '@Designers']]])]);
    await waitFor(async () => (await list(carol)).notifications.length >= 1, {message: 'Carol told'});
    assert.equal((await list(carol)).notifications.length, 1, 'once, as a person and as a team member');
  });

  await step('assigning a task tells the assignee', async () => {
    const container = crypto.randomUUID();
    const task = crypto.randomUUID();
    await write(alice.page, workspaceId, [
      {'item-id': container, 'parent-id': boardId, 'item-type': 'task-container', data: {}},
      {'item-id': task, 'parent-id': container, 'item-type': 'task', title: 'Ship it', data: {title: 'Ship it', 'follower-ids': set([uuid(aliceId)])}}]);
    assert.equal((await list(bob)).notifications.filter(n => n['notification-reason'] === 'assignment').length, 0);
    await write(alice.page, workspaceId, [
      {'item-id': task, 'parent-id': container, 'item-type': 'task', title: 'Ship it', data: {title: 'Ship it', 'assigned-to': uuid(bob.id), 'follower-ids': set([uuid(aliceId)])}}]);
    const n = (await waitFor(async () => {
      const l = (await list(bob)).notifications.filter(n => n['notification-reason'] === 'assignment');
      return l.length ? l : null;
    }, {message: 'assignment'}))[0];
    assert.equal(n['item-id'], task);
    assert.equal(n['board-id'], boardId);
    assert.equal(n.excerpt, 'Ship it');
    // A comment on the task tells its followers.
    await write(bob.page, workspaceId, [text(crypto.randomUUID(), boardId, bob.id, task, [[':p', 'Started']])]);
    const told = await waitFor(async () => {
      const l = (await list(alice)).notifications.filter(n => n['notification-reason'] === 'comment');
      return l.length ? l : null;
    }, {message: 'follower told'});
    assert.equal(told[0]['item-id'], task);
  });

  await step('following a board tells the follower of each new comment', async () => {
    await api(dave.page, 'notifications.follow-board', {'board-id': boardId});
    assert.deepEqual((await api(dave.page, 'notifications.get-followed-boards', {'workspace-id': workspaceId}))['board-ids'], [boardId]);
    const before = (await list(dave)).notifications.length;
    const id = crypto.randomUUID();
    await write(alice.page, workspaceId, [text(id, boardId, aliceId, objectId, [[':p', 'Anyone seen this?']])]);
    const n = (await waitFor(async () => {
      const l = (await list(dave)).notifications;
      return l.length === before + 1 ? l : null;
    }, {message: 'follower told'}))[0];
    assert.equal(n['notification-reason'], 'comment');
    assert.equal(n['comment-id'], id);
    await api(dave.page, 'notifications.follow-board', {'board-id': boardId, flag: false});
    assert.deepEqual((await api(dave.page, 'notifications.get-followed-boards', {'workspace-id': workspaceId}))['board-ids'], []);
    await write(alice.page, workspaceId, [text(crypto.randomUUID(), boardId, aliceId, objectId, [[':p', 'Never mind']])]);
    await new Promise(r => setTimeout(r, 400));
    assert.equal((await list(dave)).notifications.length, before + 1, 'no more after unfollowing');
  });

  await step('the inbox marks read, unread and everything, deletes and brings back', async () => {
    const all = await list(bob);
    const [first, second] = all.notifications;
    assert.equal(all['total-count'], all.notifications.length);
    const read = await api(bob.page, 'notifications.set-read', {'workspace-id': workspaceId, 'notification-ids': [first['notification-id']]});
    assert.equal(read['unread-count'], all['unread-count'] - 1);
    assert.equal((await api(bob.page, 'notifications.get', {'workspace-id': workspaceId, 'notification-ids': [first['notification-id']]})).notifications[0].read, true);
    const unread = await api(bob.page, 'notifications.set-read', {'workspace-id': workspaceId, 'notification-ids': [first['notification-id']], flag: false});
    assert.equal(unread['unread-count'], all['unread-count']);
    const gone = await api(bob.page, 'notifications.delete', {'workspace-id': workspaceId, 'notification-ids': [second['notification-id']]});
    assert.equal(gone['total-count'], all['total-count'] - 1);
    assert.ok(!(await list(bob)).notifications.some(n => n['notification-id'] === second['notification-id']));
    const back = await api(bob.page, 'notifications.undelete', {'workspace-id': workspaceId, 'notification-ids': [second['notification-id']]});
    assert.equal(back['total-count'], all['total-count']);
    // Pages: newest first, then the rest after the cursor.
    const page1 = await list(bob, {limit: 1});
    assert.equal(page1.notifications.length, 1);
    assert.equal(page1['has-more?'], true);
    const page2 = await list(bob, {limit: 100, cursor: page1.cursor});
    assert.equal(page2.notifications.length, all.notifications.length - 1);
    assert.equal(page2['has-more?'], false);
    // Nobody reads another's.
    assert.equal((await api(alice.page, 'notifications.get', {'workspace-id': workspaceId, 'notification-ids': [first['notification-id']]})).notifications.length, 0);
    const allRead = await api(bob.page, 'notifications.set-read', {'workspace-id': workspaceId, 'all?': true});
    assert.equal(allRead['unread-count'], 0);
    const wiped = await api(bob.page, 'notifications.delete', {'workspace-id': workspaceId, 'all?': true});
    assert.equal(wiped['total-count'], 0);
    assert.equal((await list(bob)).notifications.length, 0);
  });

  await step('a commenter comments and nothing else', async () => {
    const mine = crypto.randomUUID();
    await write(carol.page, workspaceId, [text(mine, boardId, carol.id, objectId, [[':p', 'A thought']])]);
    // …and changes it, but not another’s.
    await write(carol.page, workspaceId, [text(mine, boardId, carol.id, objectId, [[':p', 'A better thought']])]);
    const others = (await api(carol.page, 'items.sync', {'workspace-id': workspaceId, since: 0})).items.filter(i => i['item-type'] === 'comment' && i.data.includes('Draft'));
    assert.ok(others.length);
    await assert.rejects(write(carol.page, workspaceId, [{'item-id': others[0]['item-id'], 'parent-id': boardId, 'item-type': 'comment', data: {content: [[':p', 'mine now']]}}]), /403/);
    await assert.rejects(write(carol.page, workspaceId, [{'item-id': crypto.randomUUID(), 'parent-id': boardId, 'item-type': 'object', data: {}}]), /403/);
    // She can't overwrite a board object with a "comment" either.
    const objectItem = crypto.randomUUID();
    await write(alice.page, workspaceId, [{'item-id': objectItem, 'parent-id': boardId, 'item-type': 'object', data: {'object-type': ':sticky'}}]);
    await assert.rejects(write(carol.page, workspaceId, [{'item-id': objectItem, 'parent-id': boardId, 'item-type': 'comment', data: {}}]), /403/);
    // A viewer comments on nothing.
    await assert.rejects(write(dave.page, workspaceId, [text(crypto.randomUUID(), boardId, dave.id, objectId, [[':p', 'Hm']])]), /403/);
    // She reads the board and the roles list says so.
    const members = await api(alice.page, 'workspace.list-members', {'workspace-id': workspaceId});
    assert.equal(members.find(m => m['user-id'] === carol.id).role, 'commenter');
    const stats = await api(alice.page, 'workspace.get-member-stats', {'workspace-id': workspaceId});
    assert.equal(stats.editors, 2, 'Alice and Bob: commenters and viewers are not editors');
  });

  await step('recipients and mention suggestions: members, teams and the thread’s people', async () => {
    const r = await api(bob.page, 'items.comments.recipients', {'item-id': globalThis.root});
    const names = r.members.map(m => m.name).sort();
    assert.deepEqual(names, ['Alice', 'Bob', 'Carol', 'Dave']);
    assert.deepEqual(r.teams.map(t => t.name), ['Designers']);
    assert.deepEqual(r['participant-ids'].slice().sort(), [aliceId, bob.id].sort());
    assert.deepEqual(r['notified-ids'].slice().sort(), [aliceId, bob.id].sort());
    const found = await api(bob.page, 'items.list-mention-suggestions', {'item-id': globalThis.root, 'search-text': 'alic'});
    assert.deepEqual(found.suggestions.map(s => s.name), ['Alice']);
    assert.equal(found.suggestions[0].kind, 'user');
    const team = await api(bob.page, 'items.list-mention-suggestions', {'item-id': globalThis.root, 'search-text': 'desi'});
    assert.deepEqual(team.suggestions.map(s => [s.kind, s.name]), [['team', 'Designers']]);
    const first = await api(bob.page, 'items.list-mention-suggestions', {'item-id': globalThis.root, 'self-first?': true, limit: 2});
    assert.equal(first.suggestions[0]['user-id'], bob.id);
    assert.equal(first.suggestions.length, 2);
    // Someone outside the workspace may not ask.
    const outsider = await login(browser, 'Eve');
    await assert.rejects(api(outsider.page, 'items.comments.recipients', {'item-id': globalThis.root}), /403/);
    await assert.rejects(api(outsider.page, 'notifications.list', {'workspace-id': workspaceId}), /403/);
  });

  await step('a comment on a part of a diagram tells the mentioned person, with the diagram as its item', async () => {
    const diagram = crypto.randomUUID();
    const comment = crypto.randomUUID();
    const before = (await list(carol)).notifications.length;
    await write(alice.page, workspaceId, [{'item-id': diagram, 'parent-id': boardId, 'item-type': 'object', data: {'object-type': ':sequence-diagram'}}]);
    await write(alice.page, workspaceId, [partText(comment, boardId, aliceId, diagram, crypto.randomUUID(), [[':p', 'Look ', mention(carol.id, '@Carol')]])]);
    const told = await waitFor(async () => { const l = await list(carol); return l.notifications.length > before ? l : null; }, {message: 'Carol told'});
    const n = told.notifications[0];
    assert.equal(n['notification-reason'], 'mention');
    assert.equal(n['item-id'], diagram, 'the item is the diagram the part is of');
    assert.equal(n['comment-id'], comment);
    assert.equal(n['thread-id'], comment);
  });
});
