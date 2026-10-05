// Browser checks of the server's sign-in flows (built-in accounts and SSO).
//
//   BOARDS_URL=http://localhost:8711 node tests/server/auth-flows.mjs
//
// Needs a server with AUTH=builtin. Optional, for single sign-on through an
// OpenID Connect provider (e.g. the dev Zitadel): SSO_PROVIDER_ID (a provider
// added with workspace.update-sign-in-settings), SSO_USER, SSO_PASSWORD.
// Optional OWNER_EMAIL/OWNER_PASSWORD sign in an existing owner instead of
// running first-run setup.
import assert from 'node:assert/strict';
import {launchBrowser} from '../../parity/lib/harness.mjs';

const base = process.env.BOARDS_URL || 'http://localhost:8080';
const browser = await launchBrowser();
const log = (...a) => console.log('✓', ...a);

async function api(page, path, body) {
  return page.evaluate(async ([path, body]) => {
    const r = await fetch(path, {method: 'POST', headers: {'content-type': 'application/json'}, body: JSON.stringify(body ?? {})});
    return {status: r.status, body: await r.json().catch(() => null)};
  }, [path, body]);
}

try {
  const ctx = await browser.newContext();
  const page = await ctx.newPage();
  await page.goto(base + '/healthz');
  const config = await page.evaluate(async () => (await fetch('/app-config')).json());
  assert.equal(config.auth, 'builtin');
  log('app-config', JSON.stringify(config['sign-in']));

  // First run, or sign in as the owner.
  const owner = {email: process.env.OWNER_EMAIL || 'owner@example.com', password: process.env.OWNER_PASSWORD || 'owner-pass-1'};
  if (config['setup-needed']) {
    const r = await api(page, '/auth/setup', {...owner, name: 'Olive'});
    assert.equal(r.status, 200, JSON.stringify(r.body));
    log('first-run setup created the owner');
  } else {
    const bad = await api(page, '/auth/password', {email: owner.email, password: 'not-it-at-all'});
    assert.equal(bad.status, 401);
    const r = await api(page, '/auth/password', owner);
    assert.equal(r.status, 200, JSON.stringify(r.body));
    log('password sign-in');
  }
  const me = await api(page, '/api/account.get-user');
  assert.equal(me.status, 200);
  const workspace = me.body.workspaces[0]['workspace-id'];
  log('session cookie works:', me.body.email);

  // Invite someone; they open the link in a fresh browser and sign up.
  const email = `guest-${Date.now()}@example.com`;
  const inv = await api(page, '/api/workspace.invite', {params: {'workspace-id': workspace, email}});
  assert.equal(inv.status, 200, JSON.stringify(inv.body));
  const guest = await (await browser.newContext()).newPage();
  await guest.goto(inv.body['invite-url']);
  const token = new URL(guest.url()).searchParams.get('invite');
  assert.ok(token, 'the invite link lands on the sign-in page with ?invite=…, got ' + guest.url());
  const info = await api(guest, '/auth/invitation', {token});
  assert.equal(info.body.email, email);
  const signup = await api(guest, '/auth/signup', {token, name: 'Gus', password: 'gus-password'});
  assert.equal(signup.status, 200, JSON.stringify(signup.body));
  const gme = await api(guest, '/api/account.get-user');
  assert.equal(gme.body.workspaces[0]['workspace-id'], workspace);
  log('invitation sign-up joined the workspace');

  // The owner makes a reset link; the guest follows it.
  const reset = await api(page, '/api/workspace.reset-member-password', {params: {'workspace-id': workspace, 'user-id': gme.body['user-id']}});
  assert.equal(reset.status, 200, JSON.stringify(reset.body));
  const other = await (await browser.newContext()).newPage();
  await other.goto(reset.body['reset-url']);
  const rtoken = new URL(other.url()).searchParams.get('reset');
  const done = await api(other, '/auth/reset', {token: rtoken, password: 'gus-new-password'});
  assert.equal(done.status, 200);
  assert.equal((await api(guest, '/api/account.get-user')).status, 401, 'old sessions end');
  log('admin reset link');

  // Single sign-on through an OpenID Connect provider.
  if (process.env.SSO_PROVIDER_ID) {
    const sso = await (await browser.newContext()).newPage();
    await sso.goto(`${base}/auth/sso/${process.env.SSO_PROVIDER_ID}?next=/healthz`);
    await sso.fill('#loginName', process.env.SSO_USER);
    await sso.click('#submit-button');
    await sso.fill('#password', process.env.SSO_PASSWORD);
    await sso.click('#submit-button');
    // Zitadel may offer to set up 2FA; skip it.
    for (let i = 0; i < 5 && !sso.url().startsWith(base); i++) {
      const skip = await sso.$('#skip-button, button[name="skip"]');
      if (skip) await skip.click();
      await sso.waitForTimeout(1000);
    }
    await sso.waitForURL(u => u.toString().startsWith(base), {timeout: 15000});
    assert.equal(new URL(sso.url()).pathname, '/healthz', 'lands on next, got ' + sso.url());
    const sme = await api(sso, '/api/account.get-user');
    assert.equal(sme.status, 200, JSON.stringify(sme.body));
    assert.equal(sme.body.email, process.env.SSO_USER.toLowerCase());
    log('single sign-on as', sme.body.email, 'in', sme.body.workspaces.map(w => w.name).join(', '));
  }
  console.log('auth flows ok');
} finally {
  await browser.close();
}
