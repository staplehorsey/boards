// The sign-in page of a server with built-in accounts (Personal and Team):
// first-run "create the owner account", signing in (wrong password, then
// right), joining through an invitation, a workspace that requires
// two-factor sign-in (setting it up, then signing in with a code), and an
// admin's password reset link.
//
//   BOARDS_URL=http://localhost:8711 node tests/server/sign-in-page.mjs
//
// Needs a server with AUTH=builtin. On a fresh server the owner is created
// through the first-run page; otherwise OWNER_EMAIL/OWNER_PASSWORD (default
// owner@example.com / owner-pass-1) sign in.
import {createHmac} from 'node:crypto';
import {assert, run, step} from './lib.mjs';

const BASE = process.env.BOARDS_URL || 'http://localhost:8080';
const owner = {name: 'Olive', email: process.env.OWNER_EMAIL || 'owner@example.com', password: process.env.OWNER_PASSWORD || 'owner-pass-1'};

function totp(secret, at = Date.now()) {
  const alphabet = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ234567';
  let bits = '';
  for (const c of secret.replace(/\s+/g, '').toUpperCase()) bits += alphabet.indexOf(c).toString(2).padStart(5, '0');
  const key = Buffer.from(bits.match(/.{8}/g).map(b => parseInt(b, 2)));
  const counter = Buffer.alloc(8);
  counter.writeBigUInt64BE(BigInt(Math.floor(at / 30000)));
  const h = createHmac('sha1', key).update(counter).digest();
  const o = h[h.length - 1] & 15;
  return String((h.readUInt32BE(o) & 0x7fffffff) % 1e6).padStart(6, '0');
}

const inApp = page => page.waitForFunction(() => window.__boards?.connected(), null, {timeout: 20000});
const post = (page, path, body) => page.evaluate(async ([path, body]) => {
  const r = await fetch(path, {method: 'POST', headers: {'content-type': 'application/json'}, body: JSON.stringify(body)});
  return {status: r.status, body: await r.json().catch(() => null)};
}, [path, body]);

await run('sign-in page (built-in accounts)', async browser => {
  const fresh = async () => (await browser.newContext({viewport: {width: 1100, height: 800}})).newPage();
  const page = await fresh();
  const guest = {name: 'Gail', email: `gail-${Date.now()}@example.com`, password: 'gail-password'};
  let workspace, guestPage, secret, ownerSecret;

  await step('opening the app signed out shows the sign-in page (or first-run setup)', async () => {
    await page.goto(`${BASE}/`);
    await page.waitForURL(/\/auth\/login/);
    const config = await page.evaluate(async () => (await fetch('/app-config')).json());
    if (config['setup-needed']) {
      await page.getByRole('heading', {name: 'Welcome to Boards'}).waitFor();
      await page.getByLabel('Your name').fill(owner.name);
      await page.getByLabel('Email').fill(owner.email);
      await page.getByLabel(/^Password/).fill(owner.password);
      await page.getByLabel(/Workspace name/).fill('Olive & co');
      await page.getByRole('button', {name: 'Create the owner account'}).click();
      console.log('    (first-run setup created the owner)');
    } else {
      await page.getByRole('heading', {name: 'Sign in to Boards'}).waitFor();
      await page.getByLabel('Email').fill(owner.email);
      await page.getByLabel('Password', {exact: true}).fill('not-the-password');
      await page.getByRole('button', {name: 'Sign in'}).click();
      await page.getByRole('alert').filter({hasText: /isn't right|wrong|incorrect|invalid/i}).waitFor();
      await page.getByLabel('Password', {exact: true}).fill(owner.password);
      await page.getByRole('button', {name: 'Sign in'}).click();
    }
    await inApp(page);
    workspace = await page.evaluate(() => window.__boards.workspaceId());
    assert.equal((await post(page, '/auth/setup', {...owner})).status, 403, 'setup is closed once an account exists');
  });

  await step('an invited person signs up from the invitation link and lands in the workspace', async () => {
    const inv = await post(page, '/api/workspace.invite', {params: {'workspace-id': workspace, email: guest.email}});
    assert.equal(inv.status, 200, JSON.stringify(inv.body));
    guestPage = await fresh();
    await guestPage.goto(inv.body['invite-url']);
    await guestPage.getByRole('heading', {name: /^Join /}).waitFor();
    assert.equal(await guestPage.getByLabel('Email').inputValue(), guest.email);
    await guestPage.getByLabel('Your name').fill(guest.name);
    await guestPage.getByLabel(/^Password/).fill(guest.password);
    await guestPage.getByRole('button', {name: 'Join'}).click();
    await inApp(guestPage);
    assert.equal(await guestPage.evaluate(() => window.__boards.workspaceId()), workspace);
  });

  await step('when the workspace requires 2FA, the next visit sets it up and goes back to the app', async () => {
    const r = await post(page, '/api/workspace.update-sign-in', {params: {'workspace-id': workspace, 'require-2fa?': true}});
    assert.equal(r.status, 200, JSON.stringify(r.body));
    await guestPage.goto(`${BASE}/`);
    await guestPage.waitForURL(/setup-2fa=1/);
    await guestPage.getByRole('heading', {name: 'Set up two-factor sign-in'}).waitFor();
    secret = await guestPage.locator('[data-totp-secret]').textContent();
    await guestPage.getByLabel('Code from the app').fill('000000' === totp(secret) ? '111111' : '000000');
    await guestPage.getByRole('button', {name: 'Turn on and continue'}).click();
    await guestPage.getByRole('alert').waitFor();
    await guestPage.getByLabel('Code from the app').fill(totp(secret));
    await guestPage.getByRole('button', {name: 'Turn on and continue'}).click();
    await inApp(guestPage);
  });

  await step('the owner, who turned it on, is asked to set it up too', async () => {
    await page.goto(`${BASE}/`);
    await page.waitForURL(/setup-2fa=1/);
    ownerSecret = await page.locator('[data-totp-secret]').textContent();
    await page.getByLabel('Code from the app').fill(totp(ownerSecret));
    await page.getByRole('button', {name: 'Turn on and continue'}).click();
    await inApp(page);
  });

  await step('signing in again asks for the two-factor code', async () => {
    const p = await fresh();
    await p.goto(`${BASE}/`);
    await p.getByRole('heading', {name: 'Sign in to Boards'}).waitFor();
    await p.getByLabel('Email').fill(guest.email);
    await p.getByLabel('Password', {exact: true}).fill(guest.password);
    await p.getByRole('button', {name: 'Sign in'}).click();
    await p.getByLabel('Two-factor code').waitFor();
    await p.getByLabel('Two-factor code').fill(totp(secret));
    await p.getByRole('button', {name: 'Sign in'}).click();
    await inApp(p);
  });

  await step('an admin reset link lets them choose a new password', async () => {
    const off = await post(page, '/api/workspace.update-sign-in', {params: {'workspace-id': workspace, 'require-2fa?': false}});
    assert.equal(off.status, 200, JSON.stringify(off.body));
    const me = await post(guestPage, '/api/account.get-user', {});
    const reset = await post(page, '/api/workspace.reset-member-password', {params: {'workspace-id': workspace, 'user-id': me.body['user-id']}});
    assert.equal(reset.status, 200, JSON.stringify(reset.body));
    const p = await fresh();
    await p.goto(reset.body['reset-url']);
    await p.getByRole('heading', {name: 'Choose a new password'}).waitFor();
    await p.getByLabel(/New password/).fill('gail-new-password');
    await p.getByRole('button', {name: 'Save and sign in'}).click();
    await inApp(p);
    // Leave the owner as found, so the test can run again.
    const r = await post(page, '/api/account.disable-totp', {params: {code: totp(ownerSecret)}});
    assert.equal(r.status, 200, JSON.stringify(r.body));
  });
});
