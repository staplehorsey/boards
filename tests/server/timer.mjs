// The board timer: it is an item of the board (item type "timer"), so a timer
// one person starts counts down for everyone who has the board open, and
// whoever can edit pauses, resumes or closes it for all.
//
//   BOARDS_URL=http://localhost:8297 node tests/server/timer.mjs
import {api, assert, login, run, step, waitFor} from './lib.mjs';

const clockOf = page => page.getByText(/^\d\d:\d\d$/).first().textContent();

await run('timer', async browser => {
  const alice = await login(browser, 'Alice');
  const workspaceId = await alice.page.evaluate(() => window.__boards.workspaceId());
  const boardId = await alice.page.evaluate(() => window.__boards.selectedId());
  const {['invite-url']: inviteUrl} = await api(alice.page, 'workspace.invite', {'workspace-id': workspaceId, email: 'bob@test.dev'});
  const bob = await login(browser, 'Bob', new URL(inviteUrl).pathname);
  await waitFor(async () => (await bob.page.evaluate(() => window.__boards.selectedId())) === boardId, {message: 'Bob on the board'});
  for (const p of [alice.page, bob.page]) await p.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
  const timerItems = async () => (await api(alice.page, 'items.list', {'parent-id': boardId}))
    .filter(i => i['item-type'] === 'timer' && !i.deleted);

  await step('Alice starts a 2 minute timer: the server keeps it as a timer item', async () => {
    await alice.page.locator('[aria-description="All tools"]').first().click();
    await alice.page.getByText('Timer', {exact: true}).first().click();
    await alice.page.getByRole('button', {name: '2 min', exact: true}).click();
    await alice.page.getByRole('button', {name: 'Start timer', exact: true}).click();
    await waitFor(async () => (await timerItems()).length === 1, {message: 'a timer item on the server'});
    const [item] = await timerItems();
    assert.equal(item['parent-id'], boardId);
    assert.match(item.data, /total-ms/);
  });

  await step('Bob sees it count down (folded to a pill, as it is for whoever did not start it)', async () => {
    await bob.page.getByRole('button', {name: 'Expand timer', exact: true}).click({timeout: 10000});
    await bob.page.getByRole('button', {name: 'Pause timer', exact: true}).waitFor({timeout: 10000});
    await waitFor(async () => /^0[01]:\d\d$|^02:00$/.test(await clockOf(bob.page)), {message: 'about two minutes left'});
    const first = await clockOf(bob.page);
    await bob.page.waitForTimeout(2200);
    assert.notEqual(await clockOf(bob.page), first, 'the clock moves');
  });

  await step('Bob pauses it for everyone', async () => {
    await bob.page.getByRole('button', {name: 'Pause timer', exact: true}).click();
    await alice.page.getByText('Paused', {exact: true}).first().waitFor({timeout: 10000});
    const frozen = await clockOf(alice.page);
    await alice.page.waitForTimeout(1500);
    assert.equal(await clockOf(alice.page), frozen);
    assert.equal(await clockOf(bob.page), frozen, 'both show the same time');
  });

  await step('Alice resumes and closes it: it is gone for Bob, the item stays emptied', async () => {
    await alice.page.getByRole('button', {name: 'Resume timer', exact: true}).click();
    await bob.page.getByRole('button', {name: 'Pause timer', exact: true}).waitFor({timeout: 10000});
    await alice.page.getByRole('button', {name: 'Stop timer', exact: true}).click();
    await alice.page.getByRole('button', {name: 'Close', exact: true}).click();
    await bob.page.getByRole('button', {name: 'Stop timer', exact: true}).waitFor({state: 'detached', timeout: 10000});
    const [item] = await timerItems();
    assert.ok(item, 'the item is kept');
  });
});
