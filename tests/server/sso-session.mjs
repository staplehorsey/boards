// The SSO session timeout (Settings → Security): sessions signed in with
// single sign-on end after the workspace's timeout, and the app warns before
// (Session expiring soon, Extend session) and after (Session expired, Renew
// session).
//
//   BOARDS_URL=http://localhost:8731 node tests/server/sso-session.mjs
//
// Needs a server with DEV_AUTH=1 (/auth/dev-login?sso=1 starts a session the
// way single sign-on does).
import {BASE, assert, openSettings, ready, run, step, waitFor} from './lib.mjs';
import {join, rejects, user} from './lib-api.mjs';

async function open(browser, who, w, {sso, clock} = {}) {
  const page = await (await browser.newContext({viewport: {width: 1300, height: 900}})).newPage();
  if (clock) await page.clock.install();
  await page.goto(`${BASE}/auth/dev-login?email=${encodeURIComponent(who.email)}&name=${who.name}${sso ? '&sso=1' : ''}&next=${encodeURIComponent(`/?workspace=${w}`)}`);
  await ready(page);
  return page;
}
const me = page => page.evaluate(async () => (await (await fetch('/api/account.get-user', {method: 'POST', headers: {'content-type': 'application/json'}, body: '{}'})).json()));

await run('sso session', async browser => {
  const owner = user('SsoOwner'), member = user('SsoMember');
  const w = await owner.workspace('SSO');
  await join(owner, w, member, 'member');

  await step('an admin sets the timeout (in hours) in Security; others can\'t', async () => {
    const page = await open(browser, owner, w);
    const dialog = await openSettings(page);
    await dialog.getByRole('tab', {name: 'Security'}).click();
    await dialog.getByLabel('SSO session timeout in hours').fill('1');
    await dialog.locator('[data-wc=sso-session-timeout]').getByRole('button', {name: 'Save'}).click();
    await waitFor(async () => (await owner.call('account.get-user')).workspaces.find(x => x['workspace-id'] === w).data.saml['custom-timeout-secs'] === 3600,
      {message: 'timeout saved'});
    await rejects(member.call('workspace.update', {'workspace-id': w, data: {saml: {'custom-timeout-secs': 7200}}}), 403);
    await rejects(owner.call('workspace.update', {'workspace-id': w, data: {saml: {'custom-timeout-secs': 60}}}), 400);
  });

  await step('a single sign-on session ends with the timeout; a password one doesn\'t', async () => {
    const plain = await open(browser, member, w);
    assert.equal((await me(plain))['sso-session-expires'], undefined);
    const sso = await open(browser, member, w, {sso: true});
    const info = await me(sso);
    const left = new Date(info['sso-session-expires']) - Date.now();
    assert.ok(left > 55 * 60000 && left <= 60 * 60000 + 5000, `about an hour: ${left}`);
    assert.equal(info['sso-renew-url'], '/auth/login');
  });

  await step('the app warns before the session ends, and says when it has', async () => {
    const page = await open(browser, member, w, {sso: true, clock: true});
    const notice = page.locator('[data-wc=sso-session-notice]');
    assert.equal(await notice.count(), 0);
    const start = Date.now();
    // The page's clock jumps, and the 30-second check sees it.
    const at = async minutes => { await page.clock.setSystemTime(start + minutes * 60000); await page.waitForTimeout(31000); };
    await at(50);
    await notice.getByText('Session expiring soon').waitFor();
    assert.match(await notice.innerText(), /Your SSO session will expire in \d+ minutes/);
    assert.match(await notice.getByRole('link', {name: 'Extend session'}).getAttribute('href'), /^\/auth\/login\?next=/);
    await notice.getByRole('button', {name: 'Dismiss'}).click();
    await notice.waitFor({state: 'detached'});
    await at(61);
    await notice.getByText('Session expired').waitFor();
    await notice.getByText('Your SSO session has expired').waitFor();
    await notice.getByRole('link', {name: 'Renew session'}).waitFor();
  });
});
