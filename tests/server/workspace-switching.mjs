// Several workspaces, as in Slack: invitations to your email show in the
// workspace menu to join (or decline) without the link; each workspace you
// join has your own private section; the menu switches between them; and
// you leave one from it, landing in another.
//
//   BOARDS_URL=http://localhost:8731 node tests/server/workspace-switching.mjs
//
// Needs a server with DEV_AUTH=1.
import {rejects, user} from './lib-api.mjs';
import {BASE, assert, email, login, run, step, waitFor} from './lib.mjs';

// A dev-header caller with lib.mjs's email for `name` (the one login() signs in).
const as = name => ({
  async call(action, params = {}) {
    const res = await fetch(`${BASE}/api/${action}`, {method: 'POST',
      headers: {'x-dev-user': email(name), 'content-type': 'application/json'}, body: JSON.stringify({params})});
    const body = await res.json().catch(() => null);
    if (!res.ok) { const e = new Error(`${action}: ${res.status}`); e.status = res.status; e.body = body; throw e; }
    return body;
  }});

const menu = page => page.getByRole('menu', {name: 'Workspaces'});
async function openMenu(page) {
  for (let i = 0; i < 3; i++) {
    await page.getByRole('button', {name: 'Workspace menu'}).click();
    try { await menu(page).waitFor({timeout: 3000}); return; } catch {}
  }
  await menu(page).waitFor();
}

await run('workspace switching', async browser => {
  const ann = user('SwAnn'), dan = user('SwDan');
  const {page} = await login(browser, 'SwBob');
  const bob = as('SwBob');
  const own = await page.evaluate(() => window.__boards.workspaceId());
  const studio = await ann.workspace('Studio');
  const club = await dan.workspace('Club');

  await step('invitations to your email are only yours to see, take or decline', async () => {
    await ann.call('workspace.invite', {'workspace-id': studio, email: email('SwBob'), role: 'member'});
    await dan.call('workspace.invite', {'workspace-id': club, email: email('SwBob'), role: 'viewer'});
    const mine = await bob.call('account.list-invitations');
    assert.deepEqual(mine.map(i => i['workspace-name']).sort(), ['Club', 'Studio']);
    assert.equal(mine.find(i => i['workspace-name'] === 'Studio')['invited-by'], ann.email);
    // Someone else can't take Bob's invitation.
    const carl = user('SwCarl');
    assert.deepEqual(await carl.call('account.list-invitations'), []);
    await rejects(carl.call('account.accept-invitation', {'invitation-id': mine[0]['invitation-id']}), 404);
  });

  await step('the workspace menu offers to join; joining opens the workspace, with Bob\'s private section', async () => {
    await openMenu(page);
    const offer = menu(page).locator('[data-wc=joinable-in-menu]');
    await offer.getByText('Join Studio').waitFor();
    await offer.getByText(`Invited by ${ann.email}`).waitFor();
    // Decline the club's.
    await offer.getByRole('button', {name: 'Decline the invitation to Club'}).click();
    await offer.getByText('Join Club').waitFor({state: 'detached'});
    assert.ok(!(await bob.call('account.list-invitations')).some(i => i['workspace-name'] === 'Club'));
    await offer.getByText('Join Studio').click();
    await waitFor(() => page.evaluate(w => window.__boards?.workspaceId?.() === w, studio), {message: 'in Studio', timeout: 20000});
    await page.waitForFunction(() => window.__boards?.connected(), null, {timeout: 20000});
    await page.locator('[data-wc=private-section]').getByText('Private').waitFor();
    await page.locator('[data-wc=shared-section]').getByText('Studio').waitFor();
  });

  await step('the menu lists both workspaces and switches between them', async () => {
    await openMenu(page);
    await menu(page).getByRole('menuitem').filter({hasText: 'Studio'}).first().waitFor();
    await menu(page).getByRole('menuitem').filter({hasText: 'SwBob'}).first().click();
    await waitFor(() => page.evaluate(w => window.__boards?.workspaceId?.() === w, own), {message: 'back home', timeout: 20000});
    await page.waitForFunction(() => window.__boards?.connected(), null, {timeout: 20000});
    await openMenu(page);
    await menu(page).getByRole('menuitem').filter({hasText: 'Studio'}).first().click();
    await waitFor(() => page.evaluate(w => window.__boards?.workspaceId?.() === w, studio), {message: 'in Studio again', timeout: 20000});
    await page.waitForFunction(() => window.__boards?.connected(), null, {timeout: 20000});
  });

  await step('leaving from the menu explains what happens, then opens another workspace', async () => {
    await openMenu(page);
    await menu(page).getByRole('menuitem', {name: 'Leave Studio…'}).click();
    const dialog = page.locator('[data-wc=leave-workspace-dialog]');
    await dialog.getByText(/stays in the workspace, hidden from everyone/).waitFor();
    await dialog.getByRole('button', {name: 'Leave workspace'}).click();
    await waitFor(() => page.evaluate(w => window.__boards?.workspaceId?.() === w, own).catch(() => false), {message: 'home after leaving', timeout: 20000});
    const ws = (await bob.call('account.get-user')).workspaces.map(w => w['workspace-id']);
    assert.ok(!ws.includes(studio));
    // The owner has no Leave (they hand the workspace over first).
    await page.waitForFunction(() => window.__boards?.connected(), null, {timeout: 20000});
    await openMenu(page);
    assert.equal(await menu(page).getByRole('menuitem', {name: /^Leave /}).count(), 0);
  });
});
