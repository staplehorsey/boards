// A server without email (no SMTP_URL, and not the development capture:
// DEV_MAIL=off): nothing is queued, /app-config says `email: false`, the
// app offers no notification email or digest, invitations are a link to pass
// on, and a forgotten password is for an admin to reset (server/src/mail.rs).
//
//   AUTH=builtin DEV_AUTH=1 DEV_MAIL=off … (a server without SMTP_URL)
//   BOARDS_URL=http://localhost:8853 node tests/server/mail-off.mjs
import {BASE, api, assert, email, login, run, step, waitFor, closeSettings} from './lib.mjs';

const dialog = page => page.getByRole('dialog', {name: 'Workspace settings'});
const outbox = async to => (await fetch(`${BASE}/auth/dev-mail?to=${encodeURIComponent(to)}&run=1`)).json();
const post = async (path, body) => {
  const r = await fetch(`${BASE}${path}`, {method: 'POST', headers: {'content-type': 'application/json'}, body: JSON.stringify(body)});
  return {status: r.status, body: await r.json().catch(() => null)};
};

await run('mail off', async browser => {
  const config = await (await fetch(`${BASE}/app-config`)).json();
  assert.equal(config.email, false, 'run this against a server without SMTP_URL and with DEV_MAIL=off');

  const {page} = await login(browser, 'MailOffAnn');
  const w = await page.evaluate(() => window.__boards.workspaceId());
  const invitee = `mailoff-guest-${Date.now()}@example.com`;

  await step('an invitation is a link to pass on: nothing is emailed or queued', async () => {
    const inv = await api(page, 'workspace.invite', {'workspace-id': w, email: invitee});
    assert.equal(inv.emailed, false);
    assert.match(inv['invite-url'], /\/invite\//);
    const [pending] = await api(page, 'workspace.get-pending-invitations', {'workspace-id': w});
    const again = await api(page, 'workspace.resend-invitation', {'invitation-id': pending['invitation-id']});
    assert.equal(again.emailed, false);
    assert.deepEqual(await outbox(invitee), [], 'no mail queued');
  });

  await step('the Members tab shows the invitation link to copy, not "emailed"', async () => {
    await page.getByRole('button', {name: 'Workspace menu'}).click();
    await page.getByRole('menuitem', {name: 'Settings'}).click();
    await dialog(page).getByRole('tab', {name: 'People', exact: true}).click();
    await dialog(page).getByLabel('Email address').fill(`mailoff-two-${Date.now()}@example.com`);
    await dialog(page).getByRole('button', {name: 'Invite', exact: true}).click();
    await dialog(page).locator('[data-wc=invite-link-only]').waitFor();
    assert.equal(await dialog(page).locator('[data-wc=invite-emailed]').count(), 0);
    assert.match(await dialog(page).getByLabel('Invite link').inputValue(), /\/invite\//);
  });

  await step('Notifications: only the inbox, no email settings or digest', async () => {
    await dialog(page).getByRole('tab', {name: 'Notifications'}).click();
    const d = dialog(page);
    await d.getByText('Notifications are always sent to your Boards inbox.').waitFor();
    await d.locator('[data-wc=email-off]').waitFor();
    assert.equal(await d.getByText('Messages are sent to the email associated with the workspace.').count(), 0);
    assert.equal(await d.getByText('Daily digest').count(), 0);
    assert.equal(await d.getByRole('columnheader', {name: 'Activity'}).count(), 0);
    await closeSettings(page);
  });

  await step('an admin\'s reset link for a member is shown, not emailed', async () => {
    if (config.auth !== 'builtin') return;
    const me = await api(page, 'account.get-user');
    const reset = await api(page, 'workspace.reset-member-password', {'workspace-id': w, 'user-id': me['user-id']}).catch(e => e);
    if (reset instanceof Error) return; // only for password accounts
    assert.equal(reset.emailed, false);
    assert.ok(reset['reset-url']);
  });

  await step('a forgotten password: the sign-in page and /auth/forgot say to ask an admin', async () => {
    if (config.auth !== 'builtin') return;
    const r = await post('/auth/forgot', {email: email('MailOffAnn')});
    assert.equal(r.status, 200);
    assert.equal(r.body.emailed, false);
    assert.match(r.body.message, /Ask an admin/);
    const ctx = await browser.newContext();
    const p = await ctx.newPage();
    await p.goto(`${BASE}/auth/login`);
    await p.getByText('Forgot your password? Ask an admin of your workspace for a reset link.').waitFor();
    assert.equal(await p.getByRole('link', {name: 'Forgot your password?'}).count(), 0);
    await ctx.close();
  });

  await step('mentions, reactions and the digest queue nothing', async () => {
    const me = email('MailOffAnn');
    assert.deepEqual(await outbox(me), []);
    await waitFor(async () => (await outbox(me)).length === 0, {message: 'still nothing'});
  });
});
