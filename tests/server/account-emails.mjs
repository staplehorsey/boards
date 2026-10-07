// Several emails per account: add one (a six-digit code is mailed to it),
// verify it, sign in with it, choose the email each workspace uses, join a
// workspace through its domain, make it the default, remove it; in Account
// settings and through the API.
//
//   BOARDS_URL=http://localhost:8731 node tests/server/account-emails.mjs
//
// Needs a server with AUTH=builtin, DEV_AUTH=1 (mail is kept for
// /auth/dev-mail), the owner account (OWNER_EMAIL, default owner@example.com,
// password owner-pass-1; created on a fresh server) and FRESH_AUTH_SECONDS=8.
import {assert, openSettings, run, step, waitFor} from './lib.mjs';

const BASE = process.env.BOARDS_URL || 'http://localhost:8080';
const FRESH = Number(process.env.FRESH_AUTH_SECONDS || 8);
const owner = {name: 'Olive', email: process.env.OWNER_EMAIL || 'owner@example.com', password: process.env.OWNER_PASSWORD || 'owner-pass-1'};
const tag = Date.now().toString(36);

const post = (page, path, body) => page.evaluate(async ([path, body]) => {
  const r = await fetch(path, {method: 'POST', headers: {'content-type': 'application/json'}, body: JSON.stringify(body)});
  return {status: r.status, body: await r.json().catch(() => null)};
}, [path, body]);
const api = (page, action, params = {}) => post(page, `/api/${action}`, {params});
async function dev(email, action, params = {}) {
  const res = await fetch(`${BASE}/api/${action}`, {method: 'POST',
    headers: {'x-dev-user': email, 'content-type': 'application/json'}, body: JSON.stringify({params})});
  return {status: res.status, body: await res.json().catch(() => null)};
}
async function signIn(page, email, password) {
  await page.goto(`${BASE}/healthz`);
  return post(page, '/auth/password', {email, password});
}
// The newest verification code mailed to `to`.
async function code(to) {
  const mails = await (await fetch(`${BASE}/auth/dev-mail?to=${encodeURIComponent(to)}`)).json();
  const mail = mails.find(m => m.kind === 'verify-email');
  assert.ok(mail, `a verification email to ${to}`);
  return mail.text.match(/code is (\d{6})/)[1];
}

await run('account emails', async browser => {
  const fresh = async () => (await browser.newContext({viewport: {width: 1300, height: 900}})).newPage();
  const admin = await fresh();
  const me = await fresh();
  const email = `mails-${tag}@example.com`;
  const second = `mails2-${tag}@example.com`;
  const domain = `m${tag}.test`;
  const work = `ada@${domain}`;
  const password = 'mail-password-1';
  let workspace, myId;

  await step('someone with a password account adds a second email; a code is mailed to it', async () => {
    const config = await (await fetch(`${BASE}/app-config`)).json();
    const r = config['setup-needed'] ? (await admin.goto(`${BASE}/healthz`), await post(admin, '/auth/setup', owner)) : await signIn(admin, owner.email, owner.password);
    assert.equal(r.status, 200, JSON.stringify(r.body));
    workspace = (await api(admin, 'account.get-user')).body.workspaces[0]['workspace-id'];
    const inv = await api(admin, 'workspace.invite', {'workspace-id': workspace, email});
    await me.goto(`${BASE}/healthz`);
    assert.equal((await post(me, '/auth/signup', {token: inv.body['invite-url'].split('/').pop(), name: 'Ada', password})).status, 200);
    myId = (await api(me, 'account.get-user')).body['user-id'];
    assert.deepEqual((await api(me, 'account.get-user')).body.emails, [{email, 'email-confirmed': true, 'default?': true}]);
    const add = await api(me, 'account.add-email', {email: `  ${second.toUpperCase()} `});
    assert.equal(add.status, 200, JSON.stringify(add.body));
    assert.equal(add.body.email, second);
    const emails = (await api(me, 'account.get-user')).body.emails;
    assert.deepEqual(emails[1], {email: second, 'email-confirmed': false, 'default?': false});
    assert.match(await code(second), /^\d{6}$/);
    // Not yet: it can't sign in or be a workspace's email.
    assert.equal((await signIn(await fresh(), second, password)).status, 401);
    assert.equal((await api(me, 'workspace.update-member-email', {'workspace-id': workspace, email: second})).status, 400);
  });

  await step('a wrong code fails; the right one verifies the email', async () => {
    const right = await code(second);
    const wrong = right === '000000' ? '111111' : '000000';
    const bad = await api(me, 'account.verify-email', {'verify-token': wrong});
    assert.equal(bad.status, 400);
    const ok = await api(me, 'account.verify-email', {'verify-token': right});
    assert.equal(ok.status, 200, JSON.stringify(ok.body));
    assert.equal(ok.body.email, second);
    assert.equal((await api(me, 'account.get-user')).body.emails[1]['email-confirmed'], true);
    // A code works once.
    assert.equal((await api(me, 'account.verify-email', {'verify-token': right})).status, 400);
  });

  await step('the verified email signs in to the same account', async () => {
    const other = await fresh();
    assert.equal((await signIn(other, second, password)).status, 200);
    assert.equal((await api(other, 'account.get-user')).body['user-id'], myId);
  });

  await step('an email of another account can\'t be added; five wrong codes use a code up', async () => {
    const taken = await api(me, 'account.add-email', {email: owner.email});
    assert.equal(taken.status, 400);
    assert.match(taken.body.message, /another account/);
    // Someone else can't take the verified one either.
    assert.equal((await api(admin, 'account.add-email', {email: second})).status, 400);
    const third = `mails3-${tag}@example.com`;
    assert.equal((await api(me, 'account.add-email', {email: third})).status, 200);
    const right = await code(third);
    const wrong = right === '000000' ? '111111' : '000000';
    for (let i = 0; i < 5; i++) assert.equal((await api(me, 'account.verify-email', {'verify-token': wrong})).status, 400);
    assert.equal((await api(me, 'account.verify-email', {'verify-token': right})).status, 400, 'used up');
    // Asking for a new code at once is too soon.
    assert.equal((await api(me, 'account.send-verification-email', {email: third})).status, 429);
    assert.equal((await api(me, 'account.remove-email', {email: third})).status, 200);
    // Anonymous visitors and other people's emails: nothing.
    assert.equal((await api(me, 'account.send-verification-email', {email: `nobody-${tag}@example.com`})).status, 404);
  });

  await step('a workspace\'s notifications can go to the second email', async () => {
    const r = await api(me, 'workspace.update-member-email', {'workspace-id': workspace, email: second});
    assert.equal(r.status, 200, JSON.stringify(r.body));
    const w = (await api(me, 'account.get-user')).body.workspaces.find(w => w['workspace-id'] === workspace);
    assert.equal(w.email, second);
    // Not a workspace one isn't in.
    const other = (await dev(`else-${tag}@test.dev`, 'workspace.create', {name: 'Else'})).body['workspace-id'];
    assert.equal((await api(me, 'workspace.update-member-email', {'workspace-id': other, email: second})).status, 404);
  });

  await step('a verified email\'s domain can join that domain\'s workspace', async () => {
    const boss = `boss@${domain}`;
    const w = (await dev(boss, 'workspace.create', {name: `Mail domain ${tag}`})).body['workspace-id'];
    assert.equal((await dev(boss, 'workspace.create-domain', {'workspace-id': w, domain, kind: 'join'})).status, 200);
    assert.equal((await dev(boss, 'workspace.verify-domain', {domain})).body.verified, true);
    const before = (await api(me, 'workspace.list-domain-joinable')).body;
    assert.ok(!before.some(x => x['workspace-id'] === w), 'not before the email is verified');
    assert.equal((await api(me, 'account.add-email', {email: work})).status, 200);
    assert.equal((await api(me, 'workspace.join-by-domain', {'workspace-id': w})).status, 403, 'unverified');
    assert.equal((await api(me, 'account.verify-email', {'verify-token': await code(work)})).status, 200);
    const after = (await api(me, 'workspace.list-domain-joinable')).body;
    assert.ok(after.some(x => x['workspace-id'] === w), JSON.stringify(after));
  });

  await step('making an email the default asks to confirm who it is once the sign-in is old', async () => {
    await me.waitForTimeout((FRESH + 1) * 1000);
    const stale = await api(me, 'account.change-primary-email', {email: second});
    assert.equal(stale.status, 401);
    assert.equal(stale.body.error, 'fresh-token-required');
    assert.equal((await api(me, 'account.add-email', {email: `late-${tag}@example.com`})).status, 401, 'adding one too');
    assert.equal((await api(me, 'account.login', {email, password})).status, 200);
    // Only a verified email of the account.
    assert.equal((await api(me, 'account.change-primary-email', {email: `nobody-${tag}@example.com`})).status, 400);
    const ok = await api(me, 'account.change-primary-email', {email: second});
    assert.equal(ok.status, 200, JSON.stringify(ok.body));
    const user = (await api(me, 'account.get-user')).body;
    assert.equal(user.email, second);
    assert.deepEqual(user.emails.map(e => [e.email, e['default?'], e['email-confirmed']]),
      [[second, true, true], [work, false, true], [email, false, true]], 'the old default comes last, as added');
    // Both still sign in.
    assert.equal((await signIn(await fresh(), email, password)).status, 200);
    assert.equal((await signIn(await fresh(), second, password)).status, 200);
  });

  await step('removing an email: not the default; the workspace falls back; it no longer signs in', async () => {
    assert.equal((await api(me, 'account.remove-email', {email: second})).status, 400, 'the default');
    assert.equal((await api(me, 'workspace.update-member-email', {'workspace-id': workspace, email: work})).status, 200);
    assert.equal((await api(me, 'account.remove-email', {email: work})).status, 200);
    const user = (await api(me, 'account.get-user')).body;
    assert.equal(user.workspaces.find(w => w['workspace-id'] === workspace).email, second);
    assert.equal((await signIn(await fresh(), work, password)).status, 401);
    // Another account may now have it.
    assert.equal((await dev(`taker-${tag}@test.dev`, 'account.add-email', {email: work})).status, 200);
  });

  await step('in Account settings: add an email, verify it with the code, choose it for a workspace, remove it', async () => {
    const page = await fresh();
    assert.equal((await signIn(page, second, password)).status, 200);
    await page.goto(`${BASE}/`);
    await page.waitForFunction(() => window.__boards?.connected(), null, {timeout: 20000});
    await openSettings(page, 'Account settings');
    const emails = page.locator('[data-wc=account-emails]');
    await emails.locator(`[data-email="${second}"]`).getByText('Default').waitFor();
    await emails.locator(`[data-email="${email}"]`).waitFor();
    const ui = `ui-${tag}@example.com`;
    await page.locator('[data-wc=add-email]').click();
    await page.getByLabel('New email').fill(ui);
    // Adding an email needs a fresh sign-in (FRESH_AUTH_SECONDS is short in tests).
    assert.equal((await api(page, 'account.login', {email: second, password})).status, 200);
    await page.getByRole('button', {name: 'Add', exact: true}).click();
    const dialog = page.locator('[data-wc=verify-email-dialog]');
    await dialog.getByText('Verify your email').waitFor();
    await dialog.getByText(ui).waitFor();
    await dialog.getByLabel('Verification code').fill('000000' === await code(ui) ? '111111' : '000000');
    await dialog.getByRole('button', {name: 'Confirm'}).click();
    await dialog.getByText(/That code isn't right/).waitFor();
    await dialog.getByLabel('Verification code').fill(await code(ui));
    await dialog.getByRole('button', {name: 'Confirm'}).click();
    await dialog.waitFor({state: 'detached'});
    await page.getByText(`${ui} has been confirmed!`).waitFor();
    await emails.locator(`[data-email="${ui}"]`).waitFor();
    assert.equal(await emails.locator(`[data-email="${ui}"]`).getByRole('button', {name: 'Verify'}).count(), 0);
    // The workspace's email.
    await page.getByRole('button', {name: /^Email for /}).first().click();
    await page.getByRole('menuitem').filter({hasText: ui}).click();
    await waitFor(async () => (await api(page, 'account.get-user')).body.workspaces.some(w => w.email === ui), {message: 'the workspace email'});
    // Remove it from the email's menu: the workspace falls back to the default.
    await emails.getByRole('button', {name: `Email options for ${ui}`}).click();
    await page.getByRole('menuitem').filter({hasText: 'Remove'}).click();
    await emails.locator(`[data-email="${ui}"]`).waitFor({state: 'detached'});
    const user = (await api(page, 'account.get-user')).body;
    assert.ok(!user.emails.some(e => e.email === ui));
    assert.ok(!user.workspaces.some(w => w.email === ui));
  });
});
