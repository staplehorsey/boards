// Settings → Sign-in on a server with built-in accounts: the toggles and
// single sign-on providers the tab shows are the server's
// (workspace.get-sign-in / workspace.update-sign-in), and what an admin sets
// there is what the sign-in page offers (/app-config).
//
//   BOARDS_URL=http://localhost:8711 node tests/server/sign-in-settings.mjs
//
// Needs a server with AUTH=builtin. Signs in as OWNER_EMAIL/OWNER_PASSWORD
// (default owner@example.com / owner-pass-1), running first-run setup when
// the server has no account yet.
import {assert, run, step, waitFor} from './lib.mjs';

const BASE = process.env.BOARDS_URL || 'http://localhost:8080';
const owner = {email: process.env.OWNER_EMAIL || 'owner@example.com', password: process.env.OWNER_PASSWORD || 'owner-pass-1'};
const dialog = page => page.getByRole('dialog', {name: 'Workspace settings'});
const post = (page, path, body) => page.evaluate(async ([path, body]) => {
  const r = await fetch(path, {method: 'POST', headers: {'content-type': 'application/json'}, body: JSON.stringify(body)});
  return {status: r.status, body: await r.json().catch(() => null)};
}, [path, body]);

await run('sign-in settings (built-in accounts)', async browser => {
  const page = await (await browser.newContext({viewport: {width: 1300, height: 860}})).newPage();
  let workspace;

  await step('signed in as the owner', async () => {
    await page.goto(`${BASE}/healthz`);
    const config = await page.evaluate(async () => (await fetch('/app-config')).json());
    assert.equal(config.auth, 'builtin');
    const r = config['setup-needed']
      ? await post(page, '/auth/setup', {...owner, name: 'Olive'})
      : await post(page, '/auth/password', owner);
    assert.equal(r.status, 200, JSON.stringify(r.body));
    await page.goto(`${BASE}/`);
    await page.waitForFunction(() => window.__boards?.connected(), null, {timeout: 20000});
    workspace = await page.evaluate(() => window.__boards.workspaceId());
  });

  await step('the tab shows the server settings and the redirect URL to register', async () => {
    await page.getByRole('button', {name: 'Workspace menu'}).click();
    await page.getByRole('menuitem', {name: 'Settings'}).click();
    await dialog(page).getByRole('tab', {name: 'Sign-in'}).click();
    assert.equal(await dialog(page).locator('[data-redirect-uri]').textContent(), `${BASE}/auth/sso/callback`);
    assert.ok(await dialog(page).getByLabel('Email and password').isChecked());
    assert.equal(await dialog(page).getByRole('button', {name: 'Set up SAML'}).count(), 0, 'SAML needs Zitadel');
  });

  await step('set up Google: it is on, and the sign-in page offers it', async () => {
    await dialog(page).getByRole('button', {name: 'Set up Google'}).click();
    await dialog(page).getByLabel('Client ID').fill('test-client.apps.googleusercontent.com');
    await dialog(page).getByLabel('Client secret').fill('not-a-real-secret');
    await dialog(page).getByRole('button', {name: 'Save'}).click();
    await dialog(page).getByRole('button', {name: 'Turn off Google'}).waitFor();
    const config = await page.evaluate(async () => (await fetch('/app-config')).json());
    const google = config['sign-in'].sso.find(p => p.kind === 'google');
    assert.ok(google, JSON.stringify(config['sign-in']));
    assert.match(google.url, /^\/auth\/sso\/[0-9a-f-]{36}$/);
    const s = (await post(page, '/api/workspace.get-sign-in', {params: {'workspace-id': workspace}})).body;
    assert.equal(s.providers[0]['client-id'], 'test-client.apps.googleusercontent.com');
    assert.equal(s.providers[0]['has-secret'], true);
    assert.equal(s.providers[0]['client-secret'], undefined, 'the secret never comes back');
  });

  await step('password sign-in off and on again', async () => {
    await dialog(page).getByLabel('Email and password').click();
    await waitFor(async () => !(await dialog(page).getByLabel('Email and password').isChecked()), {message: 'password off'});
    let s = (await post(page, '/api/workspace.get-sign-in', {params: {'workspace-id': workspace}})).body;
    assert.equal(s['password?'], false);
    await dialog(page).getByLabel('Email and password').click();
    await waitFor(() => dialog(page).getByLabel('Email and password').isChecked(), {message: 'password on'});
    s = (await post(page, '/api/workspace.get-sign-in', {params: {'workspace-id': workspace}})).body;
    assert.equal(s['password?'], true);
  });

  await step('turning Google off removes it', async () => {
    await dialog(page).getByRole('button', {name: 'Turn off Google'}).click();
    await dialog(page).getByRole('button', {name: 'Set up Google'}).waitFor();
    const config = await page.evaluate(async () => (await fetch('/app-config')).json());
    assert.equal(config['sign-in'].sso.filter(p => p.kind === 'google').length, 0);
  });

  await step('without a provider, password sign-in stays on', async () => {
    const r = await post(page, '/api/workspace.update-sign-in', {params: {'workspace-id': workspace, 'password?': false}});
    assert.equal(r.status, 400);
    assert.match(r.body.message, /single sign-on provider/);
  });
});
