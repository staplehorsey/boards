// Workspace administration from the app's UI: the workspace menu, inviting
// by email (the invite link), joining through it, roles and removing people,
// teams, custom domains, billing, creating and switching workspaces, and
// logging out.
//
//   node tests/server/workspace.mjs     (needs a server: see tests/server/lib.mjs)
import {BASE, assert, email, login, ready, run, step, waitFor, choose, chosen} from './lib.mjs';

const dialog = page => page.getByRole('dialog', {name: 'Workspace settings'});

async function openSettings(page, tab = 'Members') {
  await page.getByRole('button', {name: 'Workspace menu'}).click();
  await page.getByRole('menuitem', {name: 'Settings'}).click();
  await dialog(page).getByRole('tab', {name: tab}).click();
}

await run('workspace administration', async browser => {
  const alice = await login(browser, 'Alice');
  const {page} = alice;
  let inviteUrl, bob;

  await step('the workspace menu shows the workspace and its actions', async () => {
    await page.getByRole('button', {name: 'Workspace menu'}).click();
    for (const item of ['Invite people...', 'Settings', 'Create new workspace', 'Log out']) {
      await page.getByRole('menuitem', {name: item}).waitFor({timeout: 3000});
    }
    await page.keyboard.press('Escape');
  });

  await step('invite by email shows the invite link and a pending invitation', async () => {
    await openSettings(page);
    await dialog(page).getByLabel('Email address').fill(email('Bob'));
    await dialog(page).getByRole('button', {name: 'Invite', exact: true}).click();
    inviteUrl = await dialog(page).getByLabel('Invite link').inputValue();
    assert.match(inviteUrl, /\/invite\/[0-9a-f]{64}$/);
    await dialog(page).getByText('Pending invitations').waitFor();
    assert.ok(await dialog(page).getByRole('button', {name: `Revoke ${email('Bob')}`}).isVisible());
  });

  await step('Bob joins through the link and lands in the workspace', async () => {
    bob = await login(browser, 'Bob', new URL(inviteUrl).pathname);
    const name = await bob.page.getByRole('button', {name: 'Workspace menu'}).textContent();
    assert.match(name, /Alice's workspace/);
  });

  await step('the member list shows Bob; Alice makes him an admin', async () => {
    await dialog(page).getByRole('tab', {name: 'Teams'}).click();
    await dialog(page).getByRole('tab', {name: 'People'}).click();
    const role = dialog(page).getByLabel(`Role of ${email('Bob')}`);
    await role.waitFor();
    assert.equal(await chosen(role), 'member');
    await choose(role, 'admin');
    await waitFor(async () => {
      const members = await bob.page.evaluate(() => fetch('/api/workspace.list-members', {method: 'POST',
        headers: {'content-type': 'application/json'},
        body: JSON.stringify({params: {'workspace-id': window.__boards.workspaceId()}})}).then(r => r.json()));
      return members.find(m => m.email.startsWith('bob-'))?.role === 'admin';
    }, {message: 'Bob as admin'});
  });

  await step('teams: create one, add and remove a member', async () => {
    await dialog(page).getByRole('tab', {name: 'Teams'}).click();
    await dialog(page).getByLabel('Team name').fill('Design');
    await dialog(page).getByRole('button', {name: 'Create team'}).click();
    const team = dialog(page).getByLabel('Team Design');
    await team.waitFor();
    await choose(team.getByLabel('Add to team'), {label: 'Bob'});
    await team.getByRole('button', {name: 'Add', exact: true}).click();
    await team.getByRole('button', {name: `Remove ${email('Bob')} from team`}).waitFor();
    await dialog(page).getByText('2 members').waitFor();
    await team.getByRole('button', {name: `Remove ${email('Bob')} from team`}).click();
    await dialog(page).getByText('1 member', {exact: true}).waitFor();
  });

  await step('custom domain: add it, see the TXT record, verify', async () => {
    await dialog(page).getByRole('tab', {name: 'Domains'}).click();
    const domain = `boards-${Date.now().toString(36)}.example.com`;
    await dialog(page).getByLabel('Domain', {exact: true}).fill(domain);
    await dialog(page).getByRole('button', {name: 'Add domain'}).click();
    const entry = dialog(page).locator(`[data-domain="${domain}"]`);
    await entry.waitFor();
    assert.equal(await entry.locator('[data-txt-name]').textContent(), `_boards-verify.${domain}`);
    assert.match(await entry.locator('[data-txt-value]').textContent(), /^boards-verify=[0-9a-f]{24}$/);
    await entry.getByRole('button', {name: 'Verify'}).click();
    await dialog(page).getByText(/wasn't found yet/).waitFor({timeout: 15000});
    await entry.getByRole('button', {name: `Remove ${domain}`}).click();
    await entry.waitFor({state: 'detached'});
  });

  await step('billing shows only when the server bills (see billing.mjs)', async () => {
    const billing = await page.evaluate(() => fetch('/app-config').then(r => r.json()).then(c => c.billing));
    assert.equal(await dialog(page).getByRole('tab', {name: 'Billing'}).count(), billing ? 1 : 0);
  });

  await step('sign-in settings: password and 2FA toggles, providers and the redirect URL', async () => {
    await dialog(page).getByRole('tab', {name: 'Sign-in'}).click();
    await dialog(page).locator('[data-redirect-uri]').waitFor();
    const settings = await page.evaluate(async w => (await fetch('/api/workspace.get-sign-in', {method: 'POST',
      headers: {'content-type': 'application/json'}, body: JSON.stringify({params: {'workspace-id': w}})})).json(),
      await page.evaluate(() => window.__boards.workspaceId()));
    assert.equal(typeof settings['password?'], 'boolean');
    assert.equal(await dialog(page).getByLabel('Email and password').isChecked(), settings['password?']);
    assert.equal(await dialog(page).locator('[data-redirect-uri]').textContent(), settings['redirect-uri']);
    for (const name of ['Set up Google', 'Set up Microsoft']) {
      await dialog(page).getByRole('button', {name}).waitFor();
    }
  });

  await step('developers: an API token, the MCP URL and an agent config that works', async () => {
    await dialog(page).getByRole('tab', {name: 'Developers'}).click();
    assert.equal(await dialog(page).getByLabel('MCP URL').inputValue(), `${BASE}/mcp`);
    await dialog(page).getByLabel('Token name').fill('Claude');
    await dialog(page).getByRole('button', {name: 'Create token'}).click();
    const token = await dialog(page).getByLabel('New API token').inputValue();
    assert.match(token, /^bds_/);
    const config = JSON.parse(await dialog(page).locator('[data-agent-config]').textContent());
    const server = config.mcpServers.boards;
    assert.equal(server.headers.Authorization, `Bearer ${token}`);
    const res = await fetch(server.url, {method: 'POST', headers: {'content-type': 'application/json', ...server.headers},
      body: JSON.stringify({jsonrpc: '2.0', id: 1, method: 'tools/call', params: {name: 'list_workspaces', arguments: {}}})});
    assert.match(JSON.stringify(await res.json()), /Alice's workspace/);
    await dialog(page).getByRole('button', {name: 'Revoke Claude'}).click();
    await dialog(page).getByRole('button', {name: 'Revoke Claude'}).waitFor({state: 'detached'});
  });

  await step('export & import: a .boards download (or a plain note while the server lacks it)', async () => {
    await dialog(page).getByRole('tab', {name: 'Export & import'}).click();
    const download = page.waitForEvent('download', {timeout: 15000}).catch(() => null);
    await dialog(page).getByRole('button', {name: 'Export workspace'}).click();
    const outcome = await Promise.race([
      download.then(d => d && `downloaded ${d.suggestedFilename()}`),
      dialog(page).getByRole('alert').filter({hasText: "doesn't offer this yet"}).waitFor({timeout: 15000}).then(() => 'not yet')
    ]);
    console.log(`    (export: ${outcome})`);
    assert.ok(outcome);
  });

  await step('Alice removes Bob from the workspace', async () => {
    await dialog(page).getByRole('tab', {name: 'People'}).click();
    await dialog(page).getByRole('button', {name: `Remove ${email('Bob')}`}).click();
    // Removing asks to confirm (and, with an offboarding folder, when Bob's files move).
    await dialog(page).locator('[data-wc=remove-member-panel]').getByRole('button', {name: 'Remove', exact: true}).click();
    await dialog(page).getByLabel(`Role of ${email('Bob')}`).waitFor({state: 'detached'});
    await dialog(page).getByRole('button', {name: 'Back to workspace'}).click();
  });

  await step('create a workspace and switch between workspaces', async () => {
    await page.getByRole('button', {name: 'Workspace menu'}).click();
    await page.getByRole('menuitem', {name: 'Create new workspace'}).click();
    const create = page.getByRole('dialog', {name: 'Create a workspace'});
    await create.getByLabel('Workspace name').fill('Side project');
    await create.getByRole('button', {name: 'Create workspace'}).click();
    await page.waitForURL(url => !url.search.includes('workspace='), {timeout: 15000});
    await ready(page);
    // The URL has no workspace= before the switch either: wait for the switch itself (create, then switch).
    await waitFor(async () => /Side project/.test(await page.getByRole('button', {name: 'Workspace menu'}).textContent()),
                  {timeout: 15000, message: 'the new workspace'});
    await ready(page);
    await page.getByRole('button', {name: 'Workspace menu'}).click();
    await page.getByRole('menuitem', {name: "Alice's workspace"}).click();
    await page.waitForTimeout(500);
    await ready(page);
    assert.match(await page.getByRole('button', {name: 'Workspace menu'}).textContent(), /Alice's workspace/);
  });

  await step('log out', async () => {
    await page.getByRole('button', {name: 'Workspace menu'}).click();
    await page.getByRole('menuitem', {name: 'Log out'}).click();
    await page.waitForURL(url => !url.pathname.startsWith('/auth/logout'), {timeout: 15000});
    const res = await page.request.post(`${BASE}/api/account.get-user`, {data: {params: {}}, failOnStatusCode: false});
    assert.equal(res.status(), 401);
  });
});
