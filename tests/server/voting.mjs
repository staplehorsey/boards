// Voting: a session on a board with a number of votes per person; everyone
// with edit access votes on objects and sees only their own votes until the
// session ends, then everyone sees the totals. Through the API (the rules:
// one session at a time, the vote limit, who may end it) and in the page (the
// Voting panel starts it, the bar votes for the selected object, the bubbles
// and the results show).
//
//   BOARDS_URL=http://localhost:8297 node tests/server/voting.mjs
import {BASE, api, assert, login, objects, run, step, waitFor} from './lib.mjs';

const mcp = async (token, name, args) => {
  const res = await fetch(`${BASE}/mcp`, {method: 'POST',
    headers: {'content-type': 'application/json', authorization: `Bearer ${token}`},
    body: JSON.stringify({jsonrpc: '2.0', id: 1, method: 'tools/call', params: {name, arguments: args}})});
  const body = await res.json();
  assert.ok(!body.result?.isError, JSON.stringify(body));
};

await run('voting', async browser => {
  const alice = await login(browser, 'Alice');
  const workspaceId = await alice.page.evaluate(() => window.__boards.workspaceId());
  const boardId = await alice.page.evaluate(() => window.__boards.selectedId());
  const {token} = await api(alice.page, 'account.create-api-token', {name: 'voting'});
  await mcp(token, 'add_objects', {board_id: boardId, objects: [
    {type: 'sticky', x: 100, y: 100, text: 'Idea A'}, {type: 'sticky', x: 500, y: 100, text: 'Idea B'}]});
  await waitFor(async () => (await objects(alice.page)).length === 2, {message: 'two ideas'});
  const [a, b] = (await objects(alice.page)).sort((x, y) => x.rect.x - y.rect.x).map(o => o.id);
  const {['invite-url']: inviteUrl} = await api(alice.page, 'workspace.invite', {'workspace-id': workspaceId, email: 'bob@test.dev'});
  const bob = await login(browser, 'Bob', new URL(inviteUrl).pathname);
  await waitFor(async () => (await bob.page.evaluate(() => window.__boards.selectedId())) === boardId, {message: 'Bob on the board'});
  const rejects = (page, action, params, code) =>
    assert.rejects(api(page, action, params), e => e.message.includes('409') && e.message.includes(code), code);

  await step('Alice starts a session with 2 votes each; only one runs at a time', async () => {
    assert.equal(await api(alice.page, 'voting.get', {'board-id': boardId}), null);
    const s = await api(alice.page, 'voting.start', {'board-id': boardId, 'votes-per-person': 2});
    assert.equal(s['running?'], true);
    assert.equal(s['votes-left'], 2);
    await rejects(alice.page, 'voting.start', {'board-id': boardId}, 'voting-in-progress');
  });

  await step('votes are limited per person and kept secret until the end', async () => {
    await api(bob.page, 'voting.vote', {'board-id': boardId, 'object-id': a, delta: 1});
    const s = await api(bob.page, 'voting.vote', {'board-id': boardId, 'object-id': a, delta: 1});
    assert.equal(s['votes-left'], 0);
    await rejects(bob.page, 'voting.vote', {'board-id': boardId, 'object-id': b, delta: 1}, 'no-votes-left');
    await rejects(bob.page, 'voting.vote', {'board-id': boardId, 'object-id': b, delta: -1}, 'no-vote-there');
    await api(alice.page, 'voting.vote', {'board-id': boardId, 'object-id': b, delta: 1});
    const seen = await api(alice.page, 'voting.get', {'board-id': boardId});
    assert.deepEqual(seen.mine, {[b]: 1});
    assert.equal(seen.votes, undefined, 'totals only at the end');
    // A vote can be taken back and moved.
    await api(bob.page, 'voting.vote', {'board-id': boardId, 'object-id': a, delta: -1});
    const moved = await api(bob.page, 'voting.vote', {'board-id': boardId, 'object-id': b, delta: 1});
    assert.deepEqual(moved.mine, {[a]: 1, [b]: 1});
  });

  await step('ending it shows everyone the totals; no votes after', async () => {
    await assert.rejects(api(bob.page, 'voting.end', {'board-id': boardId}), /403/, 'Bob did not start it');
    const ended = await api(alice.page, 'voting.end', {'board-id': boardId});
    assert.equal(ended['running?'], false);
    assert.deepEqual(ended.votes, {[a]: 1, [b]: 2});
    const aliceId = (await api(alice.page, 'account.get-user'))['user-id'];
    assert.deepEqual(ended['votes-by-user'][aliceId], {[b]: 1});
    const bobsView = await api(bob.page, 'voting.get', {'board-id': boardId});
    assert.deepEqual(bobsView.votes, {[a]: 1, [b]: 2});
    await rejects(bob.page, 'voting.vote', {'board-id': boardId, 'object-id': a, delta: 1}, 'voting-not-running');
  });

  await step('a timer ends a session by itself', async () => {
    const s = await api(alice.page, 'voting.start', {'board-id': boardId, 'duration-seconds': 10});
    assert.ok(s['ends-at'] > Date.now());
    assert.equal(s['votes-left'], null);
    await api(alice.page, 'voting.end', {'board-id': boardId});
  });

  await step('the Voting panel starts a session in the page; the bar votes for the selected note', async () => {
    await alice.page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await alice.page.locator('[aria-description="All tools"], [aria-label="All tools"]').first().click();
    await alice.page.getByText('Voting', {exact: true}).first().click();
    await alice.page.locator('#board-voting-views-start').waitFor();
    await alice.page.getByRole('button', {name: 'Start voting'}).click();
    await alice.page.locator('[data-wc="voting-bar"]').waitFor();
    // Bob hears of it live.
    await bob.page.locator('[data-wc="voting-bar"]').waitFor();
    assert.match(await alice.page.locator('[data-wc="votes-left"]').innerText(), /5 votes left/);
    // A note of its own, selected after typing: the bar votes for it.
    await alice.page.keyboard.press('Escape');
    await alice.page.locator('[aria-description="Sticky note"]').first().click();
    await alice.page.mouse.click(700, 520);
    await alice.page.waitForTimeout(300);
    await alice.page.keyboard.type('Idea C');
    await alice.page.keyboard.press('Escape');
    await waitFor(async () => !(await alice.page.locator('[data-wc="vote"]').isDisabled()), {message: 'the Vote button'});
    await alice.page.locator('[data-wc="vote"]').click();
    await waitFor(async () => /4 votes left/.test(await alice.page.locator('[data-wc="votes-left"]').innerText()), {message: '4 left'});
    await alice.page.locator('[data-wc="vote-bubbles"]').waitFor({state: 'attached'});
    // Hovering the note shows its bubble; clicking it votes again, the small one beside it takes one back.
    await alice.page.mouse.move(760, 580);
    await alice.page.locator('[data-wc="vote-bubble-minus"]').waitFor();
    await alice.page.locator('[data-wc="vote-bubble"]').click();
    await waitFor(async () => /3 votes left/.test(await alice.page.locator('[data-wc="votes-left"]').innerText()), {message: '3 left'});
    await alice.page.locator('[data-wc="vote-bubble-minus"]').click();
    await waitFor(async () => /4 votes left/.test(await alice.page.locator('[data-wc="votes-left"]').innerText()), {message: 'back to 4'});
  });

  await step('ending it in the page shows the results', async () => {
    await alice.page.locator('[data-wc="end-voting"]').click();
    await alice.page.locator('[data-wc="voting-results"]').waitFor();
    await bob.page.locator('[data-wc="voting-results"]').waitFor();
    await alice.page.locator('[data-wc="close-results"]').click();
    await waitFor(async () => (await alice.page.locator('[data-wc="voting-bar"]').count()) === 0, {message: 'the results closed'});
  });
});
