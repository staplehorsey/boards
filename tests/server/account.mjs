// The account follows the server: settings written in one browser reach the
// user's other browsers, and a workspace's members and roles show live.
//
//   node tests/server/account.mjs        (needs a server: see tests/server/lib.mjs)
import {api, assert, login, run, step, waitFor} from './lib.mjs';

const settings = page => page.evaluate(() => window.__boards.settings());
const account = page => page.evaluate(() => window.__boards.account());
const memberId = async (page, workspaceId, prefix) =>
  (await api(page, 'workspace.list-members', {'workspace-id': workspaceId})).find(m => m.email.startsWith(prefix))['user-id'];

await run('account', async browser => {
  const alice = await login(browser, 'Alice');
  const alice2 = await login(browser, 'Alice');
  let bob;
  const workspaceId = await alice.page.evaluate(() => window.__boards.workspaceId());

  await step('settings written in one browser reach the other, and stay after a reload', async () => {
    await api(alice.page, 'account.update-user-data', {data: '["^ ","~:settings",["^ ","~:hide-grid?",true]]'});
    await waitFor(async () => (await settings(alice2.page))?.['hide-grid?'] === true, {message: 'the setting at the second browser'});
    // A merge, not a replacement.
    await api(alice.page, 'account.update-user-data', {data: '["^ ","~:settings",["^ ","~:hide-multiplayer?",true]]'});
    await waitFor(async () => (await settings(alice2.page))?.['hide-multiplayer?'] === true, {message: 'the second setting'});
    await alice2.page.reload();
    await waitFor(() => alice2.page.evaluate(() => window.__boards?.connected()), {message: 'reloaded'});
    const s = await settings(alice2.page);
    assert.equal(s['hide-grid?'], true);
    assert.equal(s['hide-multiplayer?'], true);
  });

  await step('a member joining shows in the other members\' lists', async () => {
    const {['invite-url']: url} = await api(alice.page, 'workspace.invite', {'workspace-id': workspaceId, email: 'bob@test.dev'});
    const before = (await account(alice.page)).members;
    bob = await login(browser, 'Bob', new URL(url).pathname);
    await waitFor(async () => (await account(alice.page)).members > before, {message: 'Bob in Alice\'s members'});
  });

  await step('a changed role reaches the member\'s open page: the workspace turns read-only', async () => {
    const bobId = await memberId(alice.page, workspaceId, 'bob');
    assert.equal((await account(bob.page)).editor, true);
    await api(alice.page, 'workspace.update-member', {'workspace-id': workspaceId, 'user-id': bobId, role: 'viewer'});
    await waitFor(async () => (await account(bob.page)).editor === false, {message: 'Bob a viewer'});
    assert.equal((await account(bob.page)).access, 'read');
    await api(alice.page, 'workspace.update-member', {'workspace-id': workspaceId, 'user-id': bobId, role: 'member'});
    await waitFor(async () => (await account(bob.page)).editor === true, {message: 'Bob an editor again'});
    assert.equal((await account(bob.page)).access, 'readwrite');
  });

  await step('a rename shows live, and a removed member is let go', async () => {
    await api(alice.page, 'workspace.update', {'workspace-id': workspaceId, name: 'Renamed'});
    await waitFor(async () => (await account(bob.page)).name === 'Renamed', {message: 'the new name at Bob'});
    const bobId = await memberId(alice.page, workspaceId, 'bob');
    await api(alice.page, 'workspace.remove-member', {'workspace-id': workspaceId, 'user-id': bobId});
    await waitFor(async () => {
      try { return (await bob.page.evaluate(() => window.__boards?.workspaceId?.())) !== workspaceId; } catch { return false; }
    }, {timeout: 20000, message: 'Bob moved on'});
  });
});
