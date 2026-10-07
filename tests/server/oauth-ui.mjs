// The OAuth consent page (/oauth) and the connected apps in the settings:
// an MCP client asks to connect, the page says what it will be able to do
// and where it returns, Allow sends the person back with a code (Cancel with
// access_denied), and the app shows under Developers → Connected apps until
// it is removed.
//
//   BOARDS_URL=http://localhost:8850 node tests/server/oauth-ui.mjs
import {createHash, randomBytes} from 'node:crypto';
import {BASE, assert, login, run, step, waitFor} from './lib.mjs';

await run('oauth consent UI', async browser => {
  const {page} = await login(browser, 'OauthUi');
  const redirect = 'http://127.0.0.1:9/callback';
  const reg = await (await fetch(`${BASE}/oauth/register`, {method: 'POST', headers: {'content-type': 'application/json'},
    body: JSON.stringify({client_name: 'Claude', redirect_uris: [redirect]})})).json();
  const verifier = randomBytes(32).toString('base64url');
  const challenge = createHash('sha256').update(verifier).digest('base64url');
  const url = `${BASE}/oauth?${new URLSearchParams({response_type: 'code', client_id: reg.client_id, redirect_uri: redirect,
    code_challenge: challenge, code_challenge_method: 'S256', state: 's1', scope: 'files members'})}`;
  // The client's callback: the page lands there with the answer.
  let landed = null;
  await page.route(`${redirect}**`, route => { landed = route.request().url(); route.fulfill({status: 200, body: 'ok'}); });
  const consent = page.locator('[data-wc="oauth-consent"]');

  await step('the page says who asks, what it will be able to do and where it returns', async () => {
    await page.goto(url);
    await consent.getByText('What will Claude be able to do?').waitFor();
    for (const text of ['View and create files across your workspaces', 'View workspace members']) await consent.getByText(text).waitFor();
    assert.match(await consent.textContent(), /You’ll be returned to 127\.0\.0\.1 after you allow access\./);
  });

  await step('Cancel returns with access_denied', async () => {
    await consent.getByRole('button', {name: 'Cancel'}).click();
    await page.waitForURL(`${redirect}**`);
    await waitFor(() => landed, {message: 'the callback'});
    assert.equal(new URL(landed).searchParams.get('error'), 'access_denied');
    assert.equal(new URL(landed).searchParams.get('state'), 's1');
  });

  await step('Allow returns with a code the client trades for tokens', async () => {
    landed = null;
    await page.goto(url);
    await consent.getByRole('button', {name: 'Allow'}).click();
    await page.waitForURL(`${redirect}**`);
    await waitFor(() => landed, {message: 'the callback'});
    const code = new URL(landed).searchParams.get('code');
    assert.match(code, /^[0-9a-f]{64}$/);
    const res = await fetch(`${BASE}/oauth/token`, {method: 'POST', headers: {'content-type': 'application/x-www-form-urlencoded'},
      body: new URLSearchParams({grant_type: 'authorization_code', code, code_verifier: verifier, redirect_uri: redirect, client_id: reg.client_id})});
    assert.equal(res.status, 200);
  });

  await step('the app is among the connected apps until it is removed', async () => {
    await page.goto(`${BASE}/`);
    await page.waitForFunction(() => window.__boards?.connected(), null, {timeout: 20000});
    await page.getByRole('button', {name: 'Workspace menu'}).click();
    await page.getByRole('menuitem', {name: 'Settings'}).click();
    const dialog = page.getByRole('dialog', {name: 'Workspace settings'});
    await dialog.getByRole('tab', {name: 'Developers'}).click();
    const apps = dialog.locator('[data-wc="connected-apps"]');
    await apps.getByText('Claude', {exact: true}).waitFor();
    await apps.getByRole('button', {name: 'Remove Claude'}).click();
    await apps.getByText('Integration removed successfully').waitFor();
    await apps.getByText('No apps are connected.').waitFor();
  });
});
