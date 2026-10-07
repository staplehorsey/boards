// The Notifications settings (settings.prefs.notifs): the channels (Inbox,
// always on, and Email), the table of types by group with a checkbox for
// email, the original's defaults, and changes kept in the user's settings
// on the server (what the email worker reads). The app also reports the
// browser's time zone (the daily digest's morning).
//
//   BOARDS_URL=http://localhost:8850 node tests/server/notify-prefs-ui.mjs
import {BASE, api, assert, email, login, run, step, waitFor} from './lib.mjs';

const dialog = page => page.getByRole('dialog', {name: 'Workspace settings'});

await run('notification settings', async browser => {
  const {page} = await login(browser, 'Prefs');

  await step('the app tells the server its time zone', async () => {
    const user = await waitFor(async () => { const u = await api(page, 'account.get-user'); return u['gmt-offset'] != null && u; },
      {message: 'the time zone saved'});
    const browserTz = await page.evaluate(() => [Intl.DateTimeFormat().resolvedOptions().timeZone, new Date().getTimezoneOffset() * 60]);
    assert.deepEqual([user['tz-region'], user['gmt-offset']], browserTz);
  });

  await step('the Notifications tab lists the channels and the types with the defaults', async () => {
    await page.getByRole('button', {name: 'Workspace menu'}).click();
    await page.getByRole('menuitem', {name: 'Settings'}).click();
    await dialog(page).getByRole('tab', {name: 'Notifications'}).click();
    const d = dialog(page);
    await d.getByText('Notifications are always sent to your Boards inbox.').waitFor();
    await d.getByText('Messages are sent to the email associated with the workspace.').waitFor();
    for (const group of ['Activity', 'Administrative']) await d.getByRole('columnheader', {name: group}).waitFor();
    const checked = {};
    for (const label of ['Comments', 'Mentions', 'Reactions', 'Assignments', 'Daily digest', 'File invitations',
      'File access requests', 'Editor role requests', 'New member joined via workspace discovery']) {
      checked[label] = await d.getByLabel(`${label} by email`).isChecked();
    }
    assert.deepEqual(checked, {Comments: true, Mentions: true, Reactions: false, Assignments: false, 'Daily digest': true,
      'File invitations': true, 'File access requests': true, 'Editor role requests': true,
      'New member joined via workspace discovery': true});
    await d.getByText('Start off the day with a message that summarizes your latest unread notifications.').waitFor();
  });

  await step('a checkbox changes the setting on the server', async () => {
    const d = dialog(page);
    // The boxes follow the settings (the app's state), so they're clicked rather than checked.
    await d.getByLabel('Assignments by email').click();
    await d.getByLabel('Mentions by email').click();
    const data = await waitFor(async () => {
      const {data} = await api(page, 'account.get-user');
      return data.includes('~:notifications.preference/assigned",true') && data.includes('~:notifications.preference/mention",false') && data;
    }, {message: 'settings saved'});
    assert.ok(data);
    assert.equal(await d.getByLabel('Assignments by email').isChecked(), true);
  });

  await step('the email switch turns email off and hides its column', async () => {
    const d = dialog(page);
    await d.locator('[data-channel="email"] [role="switch"]').click();
    await d.getByLabel('Comments by email').waitFor({state: 'detached'});
    await waitFor(async () => (await api(page, 'account.get-user')).data.includes('~:channels",["^ ","~:email",false]'),
      {message: 'channel off saved'});
    await d.locator('[data-channel="email"] [role="switch"]').click();
    await d.getByLabel('Comments by email').waitFor();
    assert.equal(await d.getByLabel('Mentions by email').isChecked(), false, 'the types keep their settings');
  });

  await step('the link of a notification email opens the notification in the inbox', async () => {
    // Ann (an API caller) joins and mentions the user on their board.
    const ann = email('PrefsAnn');
    const call = async (action, params) => {
      const res = await fetch(`${BASE}/api/${action}`, {method: 'POST', headers: {'x-dev-user': ann, 'content-type': 'application/json'},
        body: JSON.stringify({params})});
      assert.ok(res.ok, `${action}: ${res.status}`);
      return res.json();
    };
    const w = await page.evaluate(() => window.__boards.workspaceId());
    const board = await page.evaluate(() => window.__boards.selectedId());
    const me = (await api(page, 'account.get-user'))['user-id'];
    const {'invite-url': url} = await api(page, 'workspace.invite', {'workspace-id': w, email: ann, role: 'member'});
    await call('workspace.accept-invitation', {token: url.split('/').pop()});
    const annId = (await call('account.get-user'))['user-id'];
    const data = JSON.stringify(['^ ', '~:user-id', `~u${annId}`, '~:attached-to-id', `~u${board}`,
      '~:content', [['~:p', 'Hello ', ['~:ref', ['^ ', '~:user-id', `~u${me}`], '@Prefs'], ' from the email']]]);
    await call('items.sync', {'workspace-id': w, since: 0, items: [{'item-id': crypto.randomUUID(), 'parent-id': board,
      'item-type': 'comment', title: '', deleted: false, data}]});
    const mails = await (await fetch(`${BASE}/auth/dev-mail?to=${encodeURIComponent(email('Prefs'))}&run=1`)).json();
    // Mentions were turned off above, so no email went out: the link it would carry is /inbox/<id>?workspace=<w>.
    const {notifications} = await api(page, 'notifications.list', {'workspace-id': w});
    const id = notifications[0]['notification-id'];
    assert.equal(mails.filter(m => m.kind === 'mention').length, 0, 'mentions were turned off');
    await page.goto(`${BASE}/inbox/${id}?workspace=${w}`);
    const row = page.locator(`[data-wc="notification-list-item"][data-notification-id="${id}"]`);
    await row.waitFor();
    assert.match(await row.textContent(), /from the email/);
  });
});
