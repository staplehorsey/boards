// The workspace's people: pending invitations (resend with a new link,
// revoke; only admins and whoever sent one), guests (who has what shared,
// promote to a member, remove, CSV) and roles (the owner hands over
// ownership; admins can't touch the owner).
//
//   BOARDS_URL=http://localhost:8731 node tests/server/people.mjs
//
// Needs a server with DEV_AUTH=1.
import {BASE, assert, ready, run, step, waitFor, choose} from './lib.mjs';
import {boardWrite, join, rejects, user} from './lib-api.mjs';

async function open(browser, who, w) {
  const ctx = await browser.newContext({viewport: {width: 1300, height: 900}, acceptDownloads: true});
  const page = await ctx.newPage();
  await page.goto(`${BASE}/auth/dev-login?email=${encodeURIComponent(who.email)}&name=${who.name}&next=${encodeURIComponent(`/?workspace=${w}`)}`);
  await ready(page);
  return page;
}

async function openTab(page, tab) {
  const dialog = page.getByRole('dialog', {name: 'Workspace settings'});
  for (let attempt = 0; attempt < 4 && !(await dialog.isVisible()); attempt++) {
    await page.keyboard.press('Escape');
    await page.mouse.click(700, 450);
    await page.keyboard.press('Control+k');
    await page.waitForTimeout(300);
    await page.keyboard.type('Manage people');
    await page.waitForTimeout(300);
    await page.keyboard.press('Enter');
    await dialog.waitFor({timeout: 5000}).catch(() => {});
  }
  await dialog.getByRole('tab', {name: tab, exact: true}).click();
}

await run('people', async browser => {
  const owner = user('PplOwner'), admin = user('PplAdmin'), ed = user('PplEd'), guest = user('PplGuest'), newcomer = user('PplNew');
  const w = await owner.workspace('People');
  await join(owner, w, admin, 'admin');
  await join(owner, w, ed, 'member');
  const ownerPage = await open(browser, owner, w);

  await step('resend an invitation: a new link, and the old one stops working', async () => {
    const first = await owner.call('workspace.invite', {'workspace-id': w, email: newcomer.email, role: 'member'});
    await openTab(ownerPage, 'Members');
    await ownerPage.getByRole('button', {name: `Resend ${newcomer.email}`}).click();
    await ownerPage.getByText('Invite resent.').waitFor();
    const url = await ownerPage.getByLabel('Invite link').inputValue();
    assert.notEqual(url, first['invite-url']);
    assert.match(await ownerPage.locator('[data-wc=invitation-status]').first().innerText(), /^Invited by /);
    await rejects(newcomer.call('workspace.accept-invitation', {token: first['invite-url'].split('/').pop()}), 404);
    await newcomer.call('workspace.accept-invitation', {token: url.split('/').pop()});
  });

  await step('only admins and whoever sent an invitation resend or revoke it', async () => {
    await owner.call('workspace.update', {'workspace-id': w, data: {'allow-invites': 'all'}});
    const mine = await ed.call('workspace.invite', {'workspace-id': w, email: 'friend-of-ed@example.com', role: 'viewer'});
    assert.ok(mine['invite-url']);
    const list = await ed.call('workspace.get-pending-invitations', {'workspace-id': w});
    assert.deepEqual(list.map(i => i.email), ['friend-of-ed@example.com'], 'an editor sees their own');
    const id = list[0]['invitation-id'];
    await rejects(newcomer.call('workspace.revoke-invitation', {'invitation-id': id}), 403);
    await rejects(newcomer.call('workspace.resend-invitation', {'invitation-id': id}), 403);
    assert.ok((await ed.call('workspace.resend-invitation', {'invitation-id': id}))['invite-url']);
    await admin.call('workspace.revoke-invitation', {'invite-id': id});
    assert.equal((await owner.call('workspace.get-pending-invitations', {'workspace-id': w})).length, 0);
  });

  await step('guests: what is shared with whom; promote one; remove another', async () => {
    await guest.call('account.get-user');
    const plans = boardWrite({title: 'Plans'}), notes = boardWrite({title: 'Notes'});
    await owner.write(w, [plans.item, notes.item]);
    await owner.call('items.share', {'item-id': plans.id, email: guest.email, role: 'editor'});
    await owner.call('items.share', {'item-id': notes.id, email: 'not-yet@example.com', role: 'viewer'});
    const visitor = user('PplVisitor');
    await owner.call('items.set-public-access', {'item-id': notes.id, access: 'view'});
    await visitor.call('items.open-public', {'item-id': notes.id});
    const guests = await owner.call('guests.list', {'workspace-id': w});
    assert.deepEqual(guests.map(g => g.email).sort(), [guest.email, 'not-yet@example.com', visitor.email].sort());
    assert.deepEqual(guests.find(g => g.email === guest.email)['shared-items'].map(s => [s.title, s.role]), [['Plans', 'editor']]);
    assert.equal(guests.find(g => g.email === 'not-yet@example.com')['invited?'], true);
    await rejects(ed.call('guests.list', {'workspace-id': w}), 403);

    await openTab(ownerPage, 'Guests');
    const row = ownerPage.locator(`[data-wc=guest-row][data-email="${guest.email}"]`);
    await row.getByText('Plans · editor').waitFor();
    const download = ownerPage.waitForEvent('download');
    await ownerPage.getByRole('button', {name: 'Download as CSV'}).click();
    const csv = await (await download).createReadStream().then(s => new Promise(r => { let t = ''; s.on('data', d => t += d); s.on('end', () => r(t)); }));
    assert.match(csv, new RegExp(`"${guest.email}",[^\\n]*"Plans","editor"`));
    await choose(row.getByLabel(`Promote ${guest.email} as`), 'viewer');
    await row.getByRole('button', {name: 'Promote to workspace member'}).click();
    await ownerPage.getByText('Promoted to workspace viewer').waitFor();
    await row.waitFor({state: 'detached'});
    const members = await owner.call('workspace.list-members', {'workspace-id': w});
    assert.equal(members.find(m => m.email === guest.email).role, 'viewer');

    ownerPage.once('dialog', d => d.accept());
    await ownerPage.locator(`[data-wc=guest-row][data-email="${visitor.email}"]`).getByRole('button', {name: 'Remove'}).click();
    await ownerPage.locator(`[data-wc=guest-row][data-email="${visitor.email}"]`).waitFor({state: 'detached'});
    assert.ok(!(await owner.call('guests.list', {'workspace-id': w})).some(g => g.email === visitor.email));
    assert.ok(!(await visitor.call('items.list-shared-with-me')).some(i => i['item-id'] === notes.id));
    // The board is still open to anyone with its link until its public access is off.
    await owner.call('items.set-public-access', {'item-id': notes.id, access: 'disabled'});
    await rejects(visitor.call('items.sync-shared', {'item-id': notes.id}), 403);
    // Someone who is no guest can't be "promoted" into the workspace.
    await rejects(owner.call('guests.promote', {'workspace-id': w, 'user-id': (await user('PplStranger').call('account.get-user'))['user-id'], role: 'member'}), 404);
  });

  await step('roles: admins change members but not the owner; the owner hands over ownership', async () => {
    const id = async who => (await who.call('account.get-user'))['user-id'];
    await admin.call('workspace.update-member', {'workspace-id': w, 'user-id': await id(ed), role: 'viewer'});
    await admin.call('workspace.update-member', {'workspace-id': w, 'user-id': await id(ed), editor: true});
    await rejects(admin.call('workspace.update-member', {'workspace-id': w, 'user-id': await id(owner), role: 'member'}), 403);
    await rejects(admin.call('workspace.update-member', {'workspace-id': w, 'user-id': await id(ed), role: 'owner'}), 403);
    await rejects(ed.call('workspace.update-member', {'workspace-id': w, 'user-id': await id(newcomer), role: 'admin'}), 403);
    await rejects(owner.call('workspace.update-member', {'workspace-id': w, 'user-id': await id(owner), role: 'admin'}), 403);
    await owner.call('workspace.update-member', {'workspace-id': w, 'user-id': await id(admin), role: 'owner'});
    const roles = Object.fromEntries((await owner.call('workspace.list-members', {'workspace-id': w})).map(m => [m.email, m.role]));
    assert.equal(roles[admin.email], 'owner');
    assert.equal(roles[owner.email], 'admin');
    assert.equal(roles[ed.email], 'member');
  });
});
