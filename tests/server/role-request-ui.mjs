// Requesting editor access: a viewer hovers the Create new button, asks for an
// upgrade, and the workspace's admin approves it from the Members settings.
//
//   BOARDS_URL=http://localhost:8697 node tests/server/role-request-ui.mjs
import {assert, email, login, run, step, waitFor} from './lib.mjs';

const dialog = page => page.getByRole('dialog', {name: 'Workspace settings'});

await run('role request UI', async browser => {
  const alice = await login(browser, 'RoleAlice');
  let bob;

  await step('Bob joins as a viewer', async () => {
    const {'invite-url': url} = await alice.page.evaluate(async addr => {
      const w = window.__boards.workspaceId();
      const r = await fetch('/api/workspace.invite', {method: 'POST', headers: {'content-type': 'application/json'},
        body: JSON.stringify({params: {'workspace-id': w, email: addr, role: 'viewer'}})});
      return r.json();
    }, email('RoleBob'));
    bob = await login(browser, 'RoleBob', new URL(url).pathname);
    assert.equal((await bob.page.evaluate(() => window.__boards.account())).editor, false);
  });

  await step('hovering the Create new button shows the upgrade card', async () => {
    await bob.page.locator('[data-wc="create-new"]').hover();
    const card = bob.page.locator('[data-wc="viewer-upgrade"]');
    await card.waitFor();
    assert.match(await card.innerText(), /Upgrade from a workspace viewer to an editor to create, edit, and share files\./);
    await card.getByRole('button', {name: /Request upgrade to editor/}).click();
    await bob.page.getByText('Editor access request sent!').waitFor();
    await card.getByRole('button', {name: /Upgrade requested/}).waitFor();
  });

  await step('the admin sees the request in the Members tab, live, and approves it', async () => {
    await alice.page.getByRole('button', {name: 'Workspace menu'}).click();
    await alice.page.getByRole('menuitem', {name: 'Settings'}).click();
    await dialog(alice.page).getByRole('tab', {name: 'Members'}).click();
    const requests = dialog(alice.page).locator('[data-wc="role-requests"]');
    await requests.waitFor();
    assert.match(await requests.innerText(), new RegExp(email('RoleBob')));
    await requests.getByRole('button', {name: `Approve ${email('RoleBob')}`}).click();
    await requests.waitFor({state: 'detached'});
  });

  await step('Bob can edit without reloading', async () => {
    await waitFor(async () => (await bob.page.evaluate(() => window.__boards.account())).editor, {message: 'Bob as an editor'});
    await bob.page.locator('[data-wc="create-new"]').click();
    await bob.page.getByRole('dialog').first().waitFor().catch(() => {});
  });
});
