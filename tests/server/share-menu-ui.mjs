// The share menu's Share tab, laid out as the original's (lUf): one Copy link
// and no other link; PERMISSIONS with where they come from ("Inherited from"
// the folder, whose chip opens it, or Reset); the people rows (you, the
// owner, in your Private; the workspace's editors elsewhere); Anyone with a
// link; Invite with a role and "name or email" suggesting the workspace's
// members and teams; the shares, each with its role.
//
//   BOARDS_URL=http://localhost:8297 node tests/server/share-menu-ui.mjs
// (Run it against a server that sends mail, or captures it, and one without
// (DEV_MAIL=off): the invitation's message goes by email, or to the inbox.)
import {BASE, api, assert, choose, chosen, login, run, step, waitFor} from './lib.mjs';
import {boardWrite, join, transit, user, uuid} from './lib-api.mjs';

await run('share menu', async browser => {
  const {page} = await login(browser, 'ShmAnn');
  const dialog = page.locator('[data-wc="share-dialog"]');
  const open = async () => {
    await page.locator('[data-wc="share-button"]').first().click();
    await dialog.locator('[data-wc="share-copy-link"]').waitFor();
    // The rows are there once the item's public access has loaded (the last of them).
    await dialog.locator('[data-wc="share-public-access"]').waitFor();
    // And the members' rows, once their access has loaded.
    await dialog.locator('[data-wc="share-workspace-editors"], [data-wc="share-workspace-members"]').first().waitFor();
  };
  const goTo = async id => {
    await page.goto(`${BASE}/?item=${id}`);
    await page.waitForFunction(id => window.__boards?.connected() && window.__boards.selectedId() === id, id, {timeout: 20000});
  };
  const account = await api(page, 'account.get-user');
  const w = await page.evaluate(() => window.__boards.workspaceId());
  const ws = account.workspaces.find(x => x['workspace-id'] === w);

  await step('the Share tab, top to bottom, has one link', async () => {
    await open();
    const text = (await dialog.innerText()).replace(/\s+/g, ' ');
    const order = ['Share', 'Export', 'Embed', 'Print', 'Copy link', 'Include board position', 'PERMISSIONS',
      'Workspace editors', 'Anyone with a link', 'has no access', 'Invite', 'editor'];
    let at = 0;
    for (const word of order) {
      const i = text.indexOf(word, at);
      assert.ok(i >= 0, `"${word}" after "${text.slice(Math.max(0, at - 20), at)}" in: ${text}`);
      at = i + word.length;
    }
    assert.equal(await dialog.locator('[data-wc="share-copy-link"]').count(), 1);
    assert.equal(await dialog.locator('input[readonly]').count(), 0, 'no link field');
    assert.equal(await dialog.locator('[data-wc="guest-lookup"]').getAttribute('placeholder'), 'name or email');
    assert.equal(await chosen(dialog.locator('[data-wc="share-invite-role"]')), 'editor');
    await page.keyboard.press('Escape');
    await dialog.waitFor({state: 'detached'});
  });

  // A folder in Ann's Private, with a board in it.
  const folderId = uuid();
  const board = boardWrite({parent: folderId, title: 'Private plan'});
  await api(page, 'items.sync', {'workspace-id': w, items: [
    {'item-id': folderId, 'parent-id': ws['private-section-id'], 'item-type': 'folder', title: 'Examples', data: transit({name: 'Examples'})},
    board.item]});

  await step('in your Private: you, the owner; the workspace\'s members have no access; inherited from the folder', async () => {
    await goTo(board.id);
    await open();
    const rows = dialog.locator('[data-wc="share-permissions"] [data-wc="share-access-row"]');
    assert.match(await rows.nth(0).innerText(), /ShmAnn\s*\(you\)\s*owner/);
    assert.match(await rows.nth(1).innerText(), /Workspace members/);
    assert.equal(await chosen(dialog.locator('[data-wc="share-workspace-members"]')), 'none');
    assert.match(await dialog.locator('[data-wc="share-workspace-members"]').innerText(), /have no access/);
    assert.match(await dialog.locator('[data-wc="share-inherited"]').innerText(), /Inherited from\s*Examples/);
  });

  await step('the Share button shows a lock: only you can open it', async () => {
    await page.keyboard.press('Escape');
    const share = page.locator('[data-wc="share-button"]').first();
    assert.match(await share.innerHTML(), /lock-outline-16/);
    await page.mouse.move(0, 0);
    await share.hover();
    await page.getByRole('tooltip').filter({hasText: 'Current permissions: only you can access this board'}).waitFor();
    await page.mouse.move(0, 0);
  });

  await step('the folder\'s public access is the board\'s; one of its own shows Reset, which inherits again', async () => {
    await api(page, 'items.set-public-access', {'item-id': folderId, access: 'view'});
    await page.keyboard.press('Escape');
    await open();
    // The menu reads the item's access again as it opens (it first shows what it had).
    await waitFor(async () => (await chosen(dialog.locator('[data-wc="share-public-access"]'))) === 'view', {message: 'the folder\'s access'});
    await dialog.locator('[data-wc="share-inherited"]').waitFor();
    await choose(dialog.locator('[data-wc="share-public-access"]'), 'comment');
    await dialog.locator('[data-wc="share-reset"]').waitFor();
    assert.equal(await dialog.locator('[data-wc="share-inherited"]').count(), 0);
    assert.equal((await api(page, 'items.get-public-access', {'item-id': board.id}))['own?'], true);
    await dialog.locator('[data-wc="share-reset"]').click();
    await dialog.locator('[data-wc="share-inherited"]').waitFor();
    await waitFor(async () => (await chosen(dialog.locator('[data-wc="share-public-access"]'))) === 'view', {message: 'the folder\'s again'});
    assert.equal((await api(page, 'items.get-public-access', {'item-id': board.id}))['own?'], false);
  });

  await step('the chip opens the folder', async () => {
    await dialog.locator('[data-wc="share-inherited-chip"]').click();
    await waitFor(async () => (await page.evaluate(() => window.__boards.selectedId())) === folderId, {message: 'the folder'});
    await dialog.waitFor({state: 'detached'});
  });

  await step('Invite suggests the workspace\'s members and teams, and shares with the role chosen', async () => {
    const bea = user('ShmBea');
    await bea.call('account.get-user');
    const {'invite-url': url} = await api(page, 'workspace.invite', {'workspace-id': w, email: bea.email, role: 'member'});
    await bea.call('workspace.accept-invitation', {token: url.split('/').pop()});
    await api(page, 'team.create', {'workspace-id': w, name: 'Design'});
    await goTo(board.id);
    await open();
    const lookup = dialog.locator('[data-wc="guest-lookup"]');
    const candidates = page.locator('[data-wc="candidates-popover"] [data-wc="share-candidate"]');
    await choose(dialog.locator('[data-wc="share-invite-role"]'), 'viewer');
    await lookup.fill('shmb');
    await candidates.filter({hasText: bea.email}).click();
    // The invite dialog: who, the role, a message (250 characters at most), Send.
    const invite = page.locator('[data-wc="invite-dialog"]');
    await invite.waitFor();
    // Over the menu: what is at its Send button is the dialog's.
    const onTop = await invite.locator('[data-wc="invite-send"]').evaluate(b => {
      const r = b.getBoundingClientRect();
      return b.contains(document.elementFromPoint(r.left + r.width - 10, r.top + r.height / 2));
    });
    assert.ok(onTop, 'the invite dialog is over the share menu');
    assert.match(await invite.innerText(), /Invite people to Private plan/);
    assert.match(await invite.locator('[data-wc="invite-entry"]').innerText(), new RegExp(bea.email.replace(/[.]/g, '\\.')));
    assert.equal(await chosen(invite.locator('[data-wc="invite-dialog-role"]')), 'viewer');
    await invite.locator('[data-wc="invite-message"]').fill('x'.repeat(251));
    await waitFor(() => invite.locator('[data-wc="invite-send"]').isDisabled(), {message: 'too long to send'});
    await invite.locator('[data-wc="invite-message"]').fill('Welcome aboard');
    await waitFor(async () => (await invite.locator('[data-wc="invite-message-count"]').innerText()) === '14/250', {message: 'the count'});
    await invite.locator('[data-wc="invite-send"]').click();
    await invite.waitFor({state: 'detached'});
    const rows = dialog.locator('[data-wc="share-row"]');
    await rows.filter({hasText: bea.email}).waitFor();
    assert.equal(await chosen(rows.filter({hasText: bea.email}).locator('[data-wc="share-role"]')), 'viewer');
    // The message reaches her: by email where the server sends mail, else in her inbox.
    const {email: mailOn} = await (await fetch(`${BASE}/app-config`)).json();
    if (mailOn) {
      const mails = await waitFor(async () => {
        const res = await fetch(`${BASE}/auth/dev-mail?to=${encodeURIComponent(bea.email)}&run=1`);
        const list = res.ok ? await res.json() : [];
        return list.find?.(m => m.kind === 'file-invite') && list;
      }, {message: 'the invitation email'});
      assert.match(mails.find(m => m.kind === 'file-invite').text, /Welcome aboard/);
    } else {
      const n = await waitFor(async () => (await bea.call('notifications.list', {'workspace-id': w})).notifications
        .find(n => n['notification-reason'] === 'share'), {message: 'the invitation in Bea\'s inbox'});
      assert.equal(n.excerpt, 'Welcome aboard');
      assert.equal(n['item-id'], board.id);
    }
    await lookup.fill('Desi');
    await candidates.filter({hasText: 'Design team'}).waitFor();
    await lookup.press('Enter');
    await invite.locator('[data-wc="invite-send"]').click();
    await rows.filter({hasText: 'Design team'}).waitFor();
    assert.equal(await chosen(rows.filter({hasText: 'Design team'}).locator('[data-wc="share-role"]')), 'viewer');
    // Shared already: it says so.
    await lookup.fill('Desi');
    await candidates.filter({hasText: 'Already shared'}).waitFor();
    await lookup.press('Escape');
    await waitFor(async () => (await lookup.inputValue()) === '', {message: 'Escape clears the field'});
    assert.equal(await dialog.count(), 1, 'and keeps the menu open');
    const shares = await api(page, 'items.list-shares', {'item-id': board.id});
    assert.deepEqual(shares.map(s => s.kind).sort(), ['team', 'user']);
  });

  await step('Workspace members: a private board opened to the workspace, then closed again', async () => {
    await choose(dialog.locator('[data-wc="share-workspace-members"]'), 'view');
    await waitFor(async () => (await api(page, 'items.get-member-access', {'item-id': board.id})).editors === 'view', {message: 'saved'});
    // The Share button no longer shows a lock: the workspace can open it.
    await waitFor(async () => !/lock-outline-16/.test(await page.locator('[data-wc="share-button"]').first().innerHTML()), {message: 'people, not a lock'});
    await dialog.locator('[data-wc="share-reset"]').waitFor();
    await dialog.locator('[data-wc="share-reset"]').click();
    await waitFor(async () => (await chosen(dialog.locator('[data-wc="share-workspace-members"]'))) === 'none', {message: 'closed again'});
    assert.equal((await api(page, 'items.get-member-access', {'item-id': board.id}))['own?'], false);
  });

  await step('shares of the folder it is in: a box of their own, inherited from the folder, read-only', async () => {
    await api(page, 'items.share', {'item-id': folderId, email: 'kim@example.com', role: 'editor'});
    await page.keyboard.press('Escape');
    await open();
    const box = dialog.locator('[data-wc="share-inherited-list"]');
    await box.waitFor();
    assert.match(await box.innerText(), /Inherited from\s*Examples[\s\S]*kim@example\.com/);
    assert.equal(await box.locator('[data-wc="share-role"]').getAttribute('aria-disabled'), 'true');
    assert.equal(await chosen(box.locator('[data-wc="share-role"]')), 'editor');
    assert.equal(await dialog.locator('[data-wc="share-list"]').filter({hasText: 'kim@example.com'}).count(), 0);
  });

  await step('a shared board: Workspace editors and viewers change, and Reset undoes it', async () => {
    const bwShared = boardWrite({parent: ws['shared-section-id'], title: 'Team plan'});
    await api(page, 'items.sync', {'workspace-id': w, items: [bwShared.item]});
    await page.keyboard.press('Escape');
    await goTo(bwShared.id);
    await open();
    await dialog.locator('[data-wc="share-workspace-editors"]').waitFor();
    assert.equal(await chosen(dialog.locator('[data-wc="share-workspace-editors"]')), 'edit');
    await choose(dialog.locator('[data-wc="share-workspace-editors"]'), 'comment');
    await waitFor(async () => (await api(page, 'items.get-member-access', {'item-id': bwShared.id})).editors === 'comment', {message: 'saved'});
    await dialog.locator('[data-wc="share-reset"]').click();
    await waitFor(async () => (await chosen(dialog.locator('[data-wc="share-workspace-editors"]'))) === 'edit', {message: 'the roles again'});
  });
});
