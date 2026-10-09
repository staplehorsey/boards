// Account settings and Preferences: name, photo, password, two-factor
// authentication with recovery codes, confirming who you are before
// sensitive changes, joining a workspace by email domain, deleting the
// account; and the preferences (invert zoom, color mode).
//
//   BOARDS_URL=http://localhost:8731 node tests/server/account-settings.mjs
//
// Needs a server with AUTH=builtin, DEV_AUTH=1, PLATFORM_ADMINS including
// OWNER_EMAIL (default owner@example.com, password owner-pass-1; created on a
// fresh server) and FRESH_AUTH_SECONDS=8 (how long a sign-in counts as fresh
// for sensitive changes; ten minutes by default).
import {createHmac} from 'node:crypto';
import {deflateSync} from 'node:zlib';
import {assert, run, step, waitFor} from './lib.mjs';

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

// RFC 6238 codes for a base32 secret.
function totp(secret, offset = 0) {
  const alphabet = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ234567';
  let bits = '';
  for (const c of secret.replace(/=+$/, '')) bits += alphabet.indexOf(c).toString(2).padStart(5, '0');
  const key = Buffer.from(bits.match(/.{8}/g).map(b => parseInt(b, 2)));
  const counter = Buffer.alloc(8);
  counter.writeBigUInt64BE(BigInt(Math.floor(Date.now() / 30000) + offset));
  const h = createHmac('sha1', key).update(counter).digest();
  const o = h[19] & 0xf;
  return String((h.readUInt32BE(o) & 0x7fffffff) % 1e6).padStart(6, '0');
}

// A tiny PNG (one red pixel).
function png() {
  const crc = buf => { let c = ~0; for (const b of buf) { c ^= b; for (let k = 0; k < 8; k++) c = (c >>> 1) ^ (0xedb88320 & -(c & 1)); } return ~c >>> 0; };
  const chunk = (type, data) => { const len = Buffer.alloc(4); len.writeUInt32BE(data.length); const td = Buffer.concat([Buffer.from(type), data]); const c = Buffer.alloc(4); c.writeUInt32BE(crc(td)); return Buffer.concat([len, td, c]); };
  const ihdr = Buffer.alloc(13); ihdr.writeUInt32BE(1, 0); ihdr.writeUInt32BE(1, 4); ihdr[8] = 8; ihdr[9] = 2;
  return Buffer.concat([Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]), chunk('IHDR', ihdr),
    chunk('IDAT', deflateSync(Buffer.from([0, 255, 0, 0]))), chunk('IEND', Buffer.alloc(0))]);
}

async function signIn(page, email, password, code) {
  await page.goto(`${BASE}/healthz`);
  return post(page, '/auth/password', code ? {email, password, code} : {email, password});
}

// Opens a settings page with the command menu (tries again while the app is still settling).
async function openSettings(page, title) {
  const dialog = page.getByRole('dialog', {name: 'Workspace settings'});
  for (let attempt = 0; attempt < 4; attempt++) {
    await page.keyboard.press('Escape');
    await page.mouse.click(700, 450);
    await page.keyboard.press('Control+k');
    await page.waitForTimeout(300);
    await page.keyboard.type(title);
    await page.waitForTimeout(300);
    await page.keyboard.press('Enter');
    try { await dialog.waitFor({timeout: 5000}); return; } catch {}
  }
  await dialog.waitFor();
}

await run('account settings', async browser => {
  const fresh = async () => (await browser.newContext({viewport: {width: 1300, height: 900}})).newPage();
  const admin = await fresh();
  const me = await fresh();
  const email = `acct-${tag}@example.com`;
  let password = 'first-password-1';
  let secret, codes;

  await step('someone signs up with a password and opens Account settings', async () => {
    const config = await (await fetch(`${BASE}/app-config`)).json();
    const r = config['setup-needed'] ? (await admin.goto(`${BASE}/healthz`), await post(admin, '/auth/setup', owner)) : await signIn(admin, owner.email, owner.password);
    assert.equal(r.status, 200, JSON.stringify(r.body));
    const workspace = (await api(admin, 'account.get-user')).body.workspaces[0]['workspace-id'];
    const inv = await api(admin, 'workspace.invite', {'workspace-id': workspace, email});
    await me.goto(`${BASE}/healthz`);
    assert.equal((await post(me, '/auth/signup', {token: inv.body['invite-url'].split('/').pop(), name: 'Ada Lovelace', password})).status, 200);
    await me.goto(`${BASE}/`);
    await me.waitForFunction(() => window.__boards?.connected(), null, {timeout: 20000});
    await openSettings(me, 'Account settings');
    await me.locator('[data-wc=account-settings]').waitFor();
    assert.equal(await me.locator('#account-name').innerText(), 'Ada Lovelace');
  });

  await step('change the name', async () => {
    await me.locator('[data-wc=change-name]').click();
    await me.getByLabel('First name').fill('Ada');
    await me.getByLabel('Last name').fill('King');
    await me.getByRole('button', {name: 'Save'}).click();
    await waitFor(async () => (await me.locator('#account-name').innerText()) === 'Ada King', {message: 'the new name'});
    assert.equal((await api(me, 'account.get-user')).body.name, 'Ada King');
  });

  await step('upload and remove a photo', async () => {
    await me.getByLabel('Profile photo').setInputFiles({name: 'me.png', mimeType: 'image/png', buffer: png()});
    const url = await waitFor(async () => (await api(me, 'account.get-user')).body['photo-url'], {message: 'a photo'});
    assert.match(url, /^\/avatars\/[0-9a-f-]+\?v=\d+$/);
    const res = await me.evaluate(async u => { const r = await fetch(u); return {status: r.status, type: r.headers.get('content-type')}; }, url);
    assert.deepEqual(res, {status: 200, type: 'image/png'});
    await me.locator('[data-wc=profile-photo] img').waitFor();
    // Members of the workspace see it too.
    const members = (await api(admin, 'workspace.list-members', {'workspace-id': (await api(admin, 'account.get-user')).body.workspaces[0]['workspace-id']})).body;
    assert.equal(members.find(m => m.email === email)['photo-url'], url);
    // Not anything as a photo.
    assert.equal((await api(me, 'account.update-profile', {'photo-url': 'data:image/svg+xml;base64,PHN2Zy8+'})).status, 400);
    await me.getByRole('button', {name: 'Remove'}).click();
    await waitFor(async () => (await api(me, 'account.get-user')).body['photo-url'] === null, {message: 'no photo'});
  });

  await step('change the password (the old one must be right)', async () => {
    await me.locator('[data-wc=change-password]').click();
    await me.getByLabel('Old password').fill('wrong-password');
    await me.getByLabel('New password').fill('second-password-2');
    await me.getByRole('button', {name: 'Save'}).click();
    await me.getByText('Your old password isn\'t right.').waitFor();
    await me.getByLabel('Old password').fill(password);
    await me.getByRole('button', {name: 'Save'}).click();
    await me.getByText('Password changed').waitFor();
    password = 'second-password-2';
    const other = await fresh();
    assert.equal((await signIn(other, email, password)).status, 200);
    assert.equal((await signIn(other, email, 'first-password-1')).status, 401);
  });

  await step('turn on two-factor authentication and keep the recovery codes', async () => {
    await me.getByRole('button', {name: 'Enable two-factor authentication'}).click();
    const dialog = me.locator('[data-wc=mfa-dialog]');
    await dialog.getByAltText('QR code').waitFor();
    await dialog.getByText('Enter code manually').click();
    secret = (await dialog.locator('[data-wc=mfa-secret]').innerText()).trim();
    await dialog.getByLabel('Two-factor code').fill('000000');
    await dialog.getByRole('button', {name: 'Verify'}).click();
    await dialog.getByText('That code isn\'t right. Try the current one.').waitFor();
    await dialog.getByLabel('Two-factor code').fill(totp(secret));
    await dialog.getByRole('button', {name: 'Verify'}).click();
    await dialog.getByText('Two-factor authentication enabled!').waitFor();
    codes = await dialog.locator('[data-recovery-code]').allInnerTexts();
    assert.equal(codes.length, 10);
    assert.ok(codes.every(c => /^[a-z0-9]{5}-[a-z0-9]{5}$/.test(c)), codes.join());
    await dialog.getByRole('button', {name: 'Back to workspace'}).click();
    await me.locator('[data-wc=two-factor]').getByText('Enabled').waitFor();
    assert.equal((await api(me, 'account.get-user')).body['totp-enabled'], true);
  });

  await step('signing in asks for a code; a recovery code works once', async () => {
    const other = await fresh();
    assert.equal((await signIn(other, email, password)).body.error, 'totp-required');
    assert.equal((await signIn(other, email, password, codes[0].toUpperCase())).status, 200);
    assert.equal((await signIn(other, email, password, codes[0])).status, 401, 'used up');
    assert.equal((await signIn(other, email, password, totp(secret))).status, 200);
  });

  await step('turning it off asks to confirm who it is, with a code', async () => {
    await me.waitForTimeout((FRESH + 1) * 1000);
    await me.locator('[data-wc=disable-2fa]').click();
    const reauth = me.locator('[data-wc=reauth-dialog]');
    await reauth.getByText('Enter the code shown on your two-factor authentication app.').waitFor();
    await reauth.getByLabel('Two-factor code').fill('000000');
    await reauth.getByRole('button', {name: 'Verify'}).click();
    await reauth.getByText('That code isn\'t right.').waitFor();
    // A recovery code works there too.
    await reauth.getByText('I don\'t have access to my authentication app').click();
    await reauth.getByLabel('Recovery code').fill(codes[1]);
    await reauth.getByRole('button', {name: 'Verify'}).click();
    await reauth.waitFor({state: 'detached'});
    await me.getByRole('button', {name: 'Enable two-factor authentication'}).waitFor();
    assert.equal((await api(me, 'account.get-user')).body['totp-enabled'], false);
    // And recovery codes are gone with it.
    assert.equal((await signIn(await fresh(), email, password, codes[2])).status, 200, 'no code is asked for any more');
  });

  await step('preferences: invert zoom and the color mode are kept with the account', async () => {
    await me.getByRole('tab', {name: 'Preferences'}).click();
    const row = me.locator('[data-wc=pref-invert-zoom]');
    await row.getByRole('switch').click();
    await waitFor(async () => (await api(me, 'account.get-user')).body.data.includes('invert-zoom'), {message: 'invert-zoom saved'});
    assert.equal(await row.getByRole('switch').getAttribute('aria-checked'), 'true');
    const dark = me.locator('[data-wc=pref-color-mode]').getByRole('radio', {name: /Dark/});
    await dark.click();
    await waitFor(async () => (await dark.getAttribute('aria-checked')) === 'true', {message: 'dark mode chosen'});
    await me.locator('[data-wc=pref-color-mode]').getByRole('radio', {name: /System/}).click();
  });

  await step('joining a workspace by email domain', async () => {
    const domain = `j${tag}.test`;
    const owner2 = `boss@${domain}`;
    const w = (await dev(owner2, 'workspace.create', {name: `Domain ${tag}`})).body['workspace-id'];
    assert.equal((await dev(owner2, 'workspace.create-domain', {'workspace-id': w, domain, kind: 'join'})).status, 200);
    assert.equal((await dev(owner2, 'workspace.verify-domain', {domain})).body.verified, true);
    const joiner = `new@${domain}`;
    const page = await fresh();
    await page.goto(`${BASE}/auth/dev-login?email=${encodeURIComponent(joiner)}&name=Newbie`);
    await page.waitForFunction(() => window.__boards?.connected(), null, {timeout: 20000});
    await openSettings(page, 'Account settings');
    const row = page.locator('[data-wc=joinable-workspace]').filter({hasText: `Domain ${tag}`});
    await row.getByText('1 member').waitFor();
    await row.getByRole('button', {name: 'Join workspace'}).click();
    await waitFor(() => page.evaluate(w => window.__boards?.workspaceId?.() === w, w).catch(() => false), {message: 'in the joined workspace', timeout: 20000});
    // Someone with another email domain can't.
    assert.equal((await dev(`x-${tag}@elsewhere.test`, 'workspace.join-by-domain', {'workspace-id': w})).status, 403);
  });

  await step('an owner of a workspace with other people in it can\'t delete the account', async () => {
    const boss = `boss2-${tag}@test.dev`;
    const w = (await dev(boss, 'workspace.create', {name: 'Busy'})).body['workspace-id'];
    const inv = await dev(boss, 'workspace.invite', {'workspace-id': w, email: `pal-${tag}@test.dev`});
    await dev(`pal-${tag}@test.dev`, 'workspace.accept-invitation', {token: inv.body['invite-url'].split('/').pop()});
    const r = await dev(boss, 'account.delete');
    assert.equal(r.status, 409);
    assert.equal(r.body.error, 'owns-workspaces');
  });

  await step('delete the account: type its email, confirm the password', async () => {
    await me.waitForTimeout((FRESH + 1) * 1000);
    await me.getByRole('tab', {name: 'Account'}).click();
    await me.getByRole('button', {name: 'Delete account'}).click();
    const dialog = me.locator('[data-wc=delete-account-dialog]');
    await dialog.getByLabel('Account email').fill('someone@else.com');
    assert.equal(await dialog.getByRole('button', {name: 'Delete'}).isDisabled(), true);
    await dialog.getByLabel('Account email').fill(email);
    await dialog.getByRole('button', {name: 'Delete'}).click();
    const reauth = me.locator('[data-wc=reauth-dialog]');
    await reauth.getByText('To access your account, enter your email and password').waitFor();
    await reauth.getByLabel('Password').fill('not-it-at-all');
    await reauth.getByRole('button', {name: 'Authenticate'}).click();
    await reauth.getByText('That password isn\'t right.').waitFor();
    await reauth.getByLabel('Password').fill(password);
    await reauth.getByRole('button', {name: 'Authenticate'}).click();
    await me.waitForURL(/\/auth\/login/, {timeout: 20000});
    assert.equal((await signIn(await fresh(), email, password)).status, 401);
    const members = (await api(admin, 'workspace.list-members', {'workspace-id': (await api(admin, 'account.get-user')).body.workspaces[0]['workspace-id']})).body;
    assert.ok(!members.some(m => m.email === email), 'gone from the workspace');
  });
});
