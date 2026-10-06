// Comments in the page, with several people: a commenter's comment tool, the
// badges and their clusters, the inbox (the unread count, the list, opening a
// notification), comment links, the comments panel with its settings, the
// discussion of a task's page and of a doc page.
//
//   BOARDS_URL=http://localhost:8597 node tests/server/comments.mjs
import {BASE, api, assert, login, run, step, waitFor} from './lib.mjs';

const U = Symbol('uuid');
const D = Symbol('date');
const uuid = id => ({[U]: id});
const date = ms => ({[D]: ms});
const enc = v => {
  if (v === null || v === undefined) return null;
  if (typeof v === 'string') return v.startsWith(':') ? `~${v}` : v;
  if (v[U]) return `~u${v[U]}`;
  if (v[D]) return `~m${v[D]}`;
  if (Array.isArray(v)) return v.map(enc);
  if (typeof v === 'object') return ['^ ', ...Object.entries(v).flatMap(([k, x]) => [`~:${k}`, enc(x)])];
  return v;
};
const transit = v => JSON.stringify(enc(v));
const write = (page, workspaceId, items) =>
  api(page, 'items.sync', {'workspace-id': workspaceId, since: 0,
    items: items.map(i => ({deleted: false, title: '', ...i, data: transit(i.data)}))});
const mcp = async (token, name, args) => {
  const res = await fetch(`${BASE}/mcp`, {method: 'POST',
    headers: {'content-type': 'application/json', authorization: `Bearer ${token}`},
    body: JSON.stringify({jsonrpc: '2.0', id: 1, method: 'tools/call', params: {name, arguments: args}})});
  const body = await res.json();
  assert.ok(!body.result?.isError, JSON.stringify(body));
  return body.result.structuredContent;
};
const children = async (page, parent) => (await api(page, 'items.list', {'parent-id': parent})).filter(i => i['item-type'] === 'comment');
const ALPHABET = '123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz';
const short = id => {
  let n = BigInt('0x' + id.replace(/-/g, ''));
  let out = '';
  while (n > 0n) { out = ALPHABET[Number(n % 58n)] + out; n /= 58n; }
  return out;
};
const comment = (id, board, userId, attachedTo, blocks, extra = {}) => ({
  'item-id': id, 'parent-id': board, 'item-type': 'comment',
  data: {content: blocks, 'user-id': uuid(userId), ...(attachedTo ? {'attached-to-id': uuid(attachedTo)} : {}),
         published: date(Date.now()), ...extra}});
const comments = page => page.evaluate(() => window.__boards.comments());
const note = page => page.evaluate(() => window.__boards.notifications());
const command = async (page, text) => {
  await page.mouse.move(700, 600);
  await page.keyboard.press('ControlOrMeta+k');
  await page.waitForTimeout(300);
  await page.keyboard.type(text);
  await page.waitForTimeout(300);
  if (process.env.DEBUG_MENU) console.log('menu:', (await page.locator('[data-wc="command-menu"]').textContent().catch(() => 'no menu')).slice(0, 200));
  await page.keyboard.press('Enter');
  await page.waitForTimeout(400);
};

await run('comments', async browser => {
  const alice = await login(browser, 'Alice');
  const workspaceId = await alice.page.evaluate(() => window.__boards.workspaceId());
  const boardId = await alice.page.evaluate(() => window.__boards.selectedId());
  const me = async page => (await api(page, 'account.get-user'))['user-id'];
  const aliceId = await me(alice.page);
  const {token} = await api(alice.page, 'account.create-api-token', {name: 'comments'});
  await mcp(token, 'add_objects', {board_id: boardId, objects: [{type: 'sticky', x: 300, y: 300, text: 'Idea'}]});
  await waitFor(async () => (await alice.page.evaluate(() => window.__boards.objects())).length === 1, {message: 'the sticky'});
  const stickyId = (await alice.page.evaluate(() => window.__boards.objects()))[0].id;
  const join = async (name, role) => {
    const {['invite-url']: url} = await api(alice.page, 'workspace.invite', {'workspace-id': workspaceId, email: `${name.toLowerCase()}-${Date.now()}@test.dev`, role});
    const user = await login(browser, name, new URL(url).pathname);
    user.id = await me(user.page);
    await waitFor(async () => (await user.page.evaluate(() => window.__boards.selectedId())) === boardId, {message: `${name} on the board`});
    return user;
  };
  const bob = await join('Bob', 'member');
  const carol = await join('Carol', 'commenter');
  const canvas = page => page.locator('[data-wc="comments-overlay"]').first();

  await step('a commenter gets the comment tool; c picks it and a click starts a comment', async () => {
    await waitFor(async () => (await carol.page.evaluate(() => window.__boards.account())).role === 'commenter', {message: 'role'});
    assert.equal((await carol.page.evaluate(() => window.__boards.account())).editor, false);
    await carol.page.locator('[aria-description="Add comment"]').first().waitFor();
    await carol.page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await carol.page.mouse.move(900, 600);
    await carol.page.keyboard.press('c');
    await carol.page.waitForTimeout(300);
    await carol.page.mouse.click(900, 600);
    await carol.page.locator('[data-wc="comment-save-button"]').waitFor();
    await carol.page.keyboard.type('Needs a title');
    await carol.page.locator('[data-wc="comment-save-button"]').click();
    const mine = await waitFor(async () => (await comments(carol.page)).find(c => c.text === 'Needs a title'), {message: 'her comment'});
    assert.equal(mine.userId, carol.id);
    assert.ok(mine.pos, 'on the board, on no object');
    await waitFor(async () => (await comments(alice.page)).some(c => c.text === 'Needs a title'), {message: 'Alice hears of it'});
    // The board stays read-only for her: a click with the tool put away selects, nothing moves.
    const before = await carol.page.evaluate(() => window.__boards.objects());
    await carol.page.keyboard.press('Escape');
    await carol.page.mouse.click(400, 400);
    assert.deepEqual(await carol.page.evaluate(() => window.__boards.objects()), before);
  });

  await step('badges that overlap make a cluster; it opens to a column and closes', async () => {
    const mine = (await comments(alice.page)).find(c => c.text === 'Needs a title');
    const ids = [crypto.randomUUID(), crypto.randomUUID()];
    await write(bob.page, workspaceId, ids.map((id, i) => comment(id, boardId, bob.id, null, [[':p', `Same spot ${i}`]], {pos: {x: mine.pos.x + 2 + i, y: mine.pos.y + 1}})));
    await alice.page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    const cluster = alice.page.locator('[data-wc="comment-cluster"]');
    await cluster.waitFor();
    assert.equal(await cluster.getAttribute('data-count'), '3');
    await cluster.dispatchEvent('click');
    await alice.page.locator('[data-wc="comment-cluster-expanded"]').waitFor();
    assert.equal(await alice.page.locator('[data-wc="comment-cluster"]').count(), 0);
    await alice.page.locator('[data-wc="comment-cluster-collapse"]').dispatchEvent('click');
    await alice.page.locator('[data-wc="comment-cluster"]').waitFor();
    for (const id of ids) await write(bob.page, workspaceId, [{...comment(id, boardId, bob.id, null, [[':p', 'gone']]), deleted: true}]);
    await waitFor(async () => (await alice.page.locator('[data-wc="comment-cluster"]').count()) === 0, {message: 'no cluster once they are gone'});
  });

  await step('a mention tells the inbox: the count, the list, opening it opens the thread', async () => {
    const id = crypto.randomUUID();
    await write(alice.page, workspaceId, [comment(id, boardId, aliceId, stickyId, [[':p', 'Hi ', [':ref', {'user-id': uuid(bob.id)}, '@Bob'], ' look at this']])]);
    const badge = bob.page.locator('[data-wc="inbox-badge"]');
    await badge.waitFor();
    assert.equal((await badge.textContent()).trim(), '1');
    await bob.page.getByRole('link', {name: /Inbox/}).click();
    const row = bob.page.locator('[data-wc="notification-list-item"]').first();
    await row.waitFor();
    assert.match(await row.textContent(), /Alice mentioned you/);
    assert.match(await row.textContent(), /look at this/);
    assert.equal(await bob.page.locator('[data-wc="notification-unread"]').count(), 1);
    await row.click();
    await waitFor(async () => (await bob.page.evaluate(() => window.__boards.openComment())) === id, {message: 'the thread is open'});
    await bob.page.locator('[data-wc="comment-container"]').first().waitFor();
    assert.match(await bob.page.locator('[data-wc="comment-container"]').first().textContent(), /@Bob/);
    assert.equal(await bob.page.locator('[data-wc="inbox-badge"]').count(), 0, 'read now');
    assert.equal((await note(bob.page)).unread, 0);
    // Mark as unread brings the count back; delete takes it off the list, Undo puts it back.
    await row.hover();
    await bob.page.getByRole('button', {name: 'Mark as unread'}).click();
    await bob.page.locator('[data-wc="inbox-badge"]').waitFor();
    await row.hover();
    await bob.page.getByRole('button', {name: 'Delete notification'}).click();
    await waitFor(async () => (await note(bob.page)).total === 0, {message: 'deleted'});
    await bob.page.getByText('Undo', {exact: true}).click();
    await waitFor(async () => (await note(bob.page)).total === 1, {message: 'back'});
    globalThis.mentionId = id;
  });

  await step('a comment link opens the board with the thread focused', async () => {
    const id = globalThis.mentionId;
    const board = await bob.page.evaluate(() => document.title);
    const url = `${BASE}/${board.toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-|-$/g, '')}-comment-${short(id)}`;
    const page = await bob.ctx.newPage();
    await page.goto(url);
    await page.waitForFunction(() => window.__boards?.connected(), null, {timeout: 20000});
    await waitFor(async () => (await page.evaluate(() => window.__boards.openComment())) === id, {message: 'the thread opened by the link'});
    assert.equal(await page.evaluate(() => window.__boards.selectedId()), boardId);
    await page.locator('[data-wc="comment-container"]').first().waitFor();
    await page.close();
  });

  await step('the comments panel lists the threads, its settings keep resolved ones apart', async () => {
    await alice.page.keyboard.press('Escape');
    await command(alice.page, 'Show comments panel');
    const panel = alice.page.locator('[data-wc="comments-panel"]');
    await panel.waitFor();
    const rows = panel.locator('[data-wc="comment-sidebar-thread"]');
    await waitFor(async () => (await rows.count()) === 2, {message: 'two threads'});
    assert.match(await panel.textContent(), /2 comments/);
    // Resolve one from the thread: it leaves the panel and the board until shown.
    const thread = (await comments(alice.page)).find(c => c.text.startsWith('Hi '));
    await write(alice.page, workspaceId, [comment(thread.id, boardId, aliceId, stickyId,
      [[':p', 'Hi ', [':ref', {'user-id': uuid(bob.id)}, '@Bob'], ' look at this']], {resolved: date(Date.now())})]);
    await waitFor(async () => (await rows.count()) === 1, {message: 'one left'});
    await panel.getByText('Comment settings').click();
    await panel.getByRole('switch', {name: 'Show resolved comments'}).click();
    await waitFor(async () => (await rows.count()) === 2, {message: 'resolved shown'});
    // A row focuses its thread on the board.
    await rows.first().click();
    await waitFor(async () => !!(await alice.page.evaluate(() => window.__boards.openComment())), {message: 'a thread open'});
    await panel.getByRole('switch', {name: 'Receive notifications for all comments'}).click();
    await waitFor(async () => (await api(alice.page, 'notifications.get-followed-boards', {'workspace-id': workspaceId}))['board-ids'].includes(boardId), {message: 'following'});
    await alice.page.keyboard.press('Escape');
    await command(alice.page, 'Hide comments panel');
    await panel.waitFor({state: 'detached'});
    await command(alice.page, 'Show comments panel');
    await panel.getByRole('button', {name: 'Close'}).click();
    await panel.waitFor({state: 'detached'});
  });

  await step('a task’s page has a discussion that starts, replies and resolves in place', async () => {
    const added = await mcp(token, 'add_objects', {board_id: boardId, objects: [{type: 'card', x: 700, y: 300, text: 'Ship it'}]});
    const board = await mcp(token, 'get_board', {board_id: boardId});
    const taskId = board.objects.find(o => o.type === 'card').task_item;
    assert.ok(taskId, JSON.stringify(added));
    await alice.page.goto(`${BASE}/ship-it-${short(taskId)}`);
    await alice.page.waitForFunction(() => window.__boards?.connected(), null, {timeout: 20000});
    const discussion = alice.page.locator('[data-wc="discussion"]');
    await discussion.waitFor();
    await discussion.getByText('Start a new thread…').click();
    await alice.page.keyboard.type('Who takes this?');
    await alice.page.locator('[data-wc="comment-save-button"]').click();
    const thread = discussion.locator('[data-wc="discussion-thread"]');
    await thread.waitFor();
    assert.match(await thread.textContent(), /Who takes this\?/);
    // Replying happens under the comment.
    await thread.getByText('Reply…').click();
    await alice.page.keyboard.type('I do');
    await alice.page.locator('[data-wc="comment-save-button"]').click();
    await waitFor(async () => (await thread.locator('[data-wc="comment-container"]').count()) === 2, {message: 'the reply shows'});
    await waitFor(async () => {
      const cs = await children(alice.page, boardId);
      return cs.some(c => c.data.includes('I do')) && cs.some(c => c.data.includes('Who takes this?'));
    }, {message: 'both comments are on the server'});
    await alice.page.getByRole('button', {name: 'Resolve'}).first().click();
    await waitFor(async () => (await thread.getByText('Re-Open').count()) === 1, {message: 'resolved'});
    assert.equal(await thread.getByText('Reply…').count(), 0, 'a resolved thread takes no replies');
  });

  await step('a doc page has a discussion and a comments button that lists its threads', async () => {
    const doc = await mcp(token, 'create_doc', {workspace_id: workspaceId, title: 'Plan', blocks: ['First paragraph']});
    const docId = doc.id || doc.item_id || doc.doc_id;
    assert.ok(docId, JSON.stringify(doc));
    await alice.page.goto(`${BASE}/plan-${short(docId)}`);
    await alice.page.waitForFunction(() => window.__boards?.connected(), null, {timeout: 20000});
    await alice.page.locator('[data-wc="page-discussion-prompt"]').dispatchEvent('click');
    await alice.page.locator('[data-wc="page-discussion"]').waitFor();
    await alice.page.keyboard.type('What about the budget?');
    await alice.page.locator('[data-wc="comment-save-button"]').dispatchEvent('click');
    await alice.page.locator('[data-wc="discussion-thread"]').waitFor();
    await waitFor(async () => (await children(alice.page, docId)).some(c => c.data.includes('What about the budget?')), {message: 'on the server'});
    await alice.page.getByRole('button', {name: 'Comments'}).dispatchEvent('click');
    const row = alice.page.locator('[data-wc="comments-panel"] [data-wc="comment-sidebar-thread"]');
    await row.waitFor();
    assert.match(await row.textContent(), /What about the budget\?/);
    await row.click();
    await waitFor(async () => !!(await alice.page.evaluate(() => window.__boards.openComment())), {message: 'the thread is open'});
    await alice.page.getByRole('button', {name: 'Comments'}).dispatchEvent('click');
    await alice.page.locator('[data-wc="comments-panel"]').waitFor({state: 'detached'});
  });
});
