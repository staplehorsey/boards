// A workspace's avatar and URL key (Settings → General): admins upload or
// remove the avatar, which members see; the URL key is checked as it is
// typed, saved, and /w/{key} opens the workspace.
//
//   BOARDS_URL=http://localhost:8731 node tests/server/workspace-identity.mjs
//
// Needs a server with DEV_AUTH=1.
import {deflateSync} from 'node:zlib';
import {BASE, assert, ready, run, step, waitFor} from './lib.mjs';
import {join, rejects, user} from './lib-api.mjs';

function png() {
  const crc = buf => { let c = ~0; for (const b of buf) { c ^= b; for (let k = 0; k < 8; k++) c = (c >>> 1) ^ (0xedb88320 & -(c & 1)); } return ~c >>> 0; };
  const chunk = (type, data) => { const len = Buffer.alloc(4); len.writeUInt32BE(data.length); const td = Buffer.concat([Buffer.from(type), data]); const c = Buffer.alloc(4); c.writeUInt32BE(crc(td)); return Buffer.concat([len, td, c]); };
  const ihdr = Buffer.alloc(13); ihdr.writeUInt32BE(1, 0); ihdr.writeUInt32BE(1, 4); ihdr[8] = 8; ihdr[9] = 2;
  return Buffer.concat([Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]), chunk('IHDR', ihdr),
    chunk('IDAT', deflateSync(Buffer.from([0, 0, 128, 255]))), chunk('IEND', Buffer.alloc(0))]);
}

async function open(browser, who, path) {
  const page = await (await browser.newContext({viewport: {width: 1300, height: 900}})).newPage();
  await page.goto(`${BASE}/auth/dev-login?email=${encodeURIComponent(who.email)}&name=${who.name}&next=${encodeURIComponent(path)}`);
  await ready(page);
  return page;
}

async function generalTab(page) {
  const dialog = page.getByRole('dialog', {name: 'Workspace settings'});
  for (let attempt = 0; attempt < 4 && !(await dialog.isVisible()); attempt++) {
    await page.keyboard.press('Escape');
    await page.mouse.click(700, 450);
    await page.keyboard.press('Control+k');
    await page.waitForTimeout(300);
    await page.keyboard.type('Workspace settings');
    await page.waitForTimeout(300);
    await page.keyboard.press('Enter');
    await dialog.waitFor({timeout: 5000}).catch(() => {});
  }
  return dialog;
}

await run('workspace identity', async browser => {
  const owner = user('IdOwner'), member = user('IdMember'), outsider = user('IdOut');
  const tag = Date.now().toString(36);
  const w = await owner.workspace('Identity');
  await join(owner, w, member, 'member');
  const info = async who => (await who.call('account.get-user')).workspaces.find(x => x['workspace-id'] === w);

  await step('the URL key: checked, saved, unique; only admins change it', async () => {
    const check = key => owner.call('workspace.validate-new-key', {'workspace-id': w, 'workspace-key': key}).then(r => r.state);
    assert.equal(await check('ab'), 'invalid');
    assert.equal(await check('admin'), 'invalid');
    assert.equal(await check(`acme-${tag}`), 'available');
    await rejects(member.call('workspace.update', {'workspace-id': w, 'workspace-key': `acme-${tag}`}), 403);
    const page = await open(browser, owner, `/?workspace=${w}`);
    const dialog = await generalTab(page);
    await dialog.locator('[data-wc=change-workspace-key]').click();
    await dialog.getByLabel('Workspace URL').fill(`acme-${tag}`);
    await dialog.locator('[data-wc=workspace-key-state]').getByText('Available').waitFor();
    await dialog.getByRole('button', {name: 'Save'}).click();
    await waitFor(async () => (await info(owner))['workspace-key'] === `acme-${tag}`, {message: 'key saved'});
    await dialog.locator('#workspace-url').getByText(`/w/acme-${tag}`).waitFor();
    const other = await outsider.workspace('Other');
    assert.equal((await outsider.call('workspace.validate-new-key', {'workspace-id': other, 'workspace-key': `acme-${tag}`})).state, 'taken');
    await rejects(outsider.call('workspace.update', {'workspace-id': other, 'workspace-key': `acme-${tag}`}), 400);
  });

  await step('/w/{key} opens the workspace', async () => {
    const page = await open(browser, member, `/w/acme-${tag}`);
    await waitFor(() => page.evaluate(w => window.__boards.workspaceId() === w, w), {message: 'in the workspace'});
    const res = await fetch(`${BASE}/w/acme-${tag}`, {redirect: 'manual'});
    assert.equal(res.headers.get('location'), `/?workspace=${w}`);
  });

  await step('the avatar: uploaded by an admin, seen by members only', async () => {
    const page = await open(browser, owner, `/?workspace=${w}`);
    const dialog = await generalTab(page);
    await dialog.getByLabel('Workspace avatar').setInputFiles({name: 'logo.png', mimeType: 'image/png', buffer: png()});
    const url = await waitFor(async () => (await info(member))['photo-url'], {message: 'an avatar'});
    assert.equal((await member.get(url.split('?')[0])).status, 200);
    assert.equal((await outsider.get(url.split('?')[0])).status, 404);
    await dialog.locator('[data-wc=workspace-avatar-setting] img').waitFor();
    await rejects(member.call('workspace.update', {'workspace-id': w, 'remove-photo': true}), 403);
    await dialog.locator('[data-wc=workspace-avatar-setting]').getByRole('button', {name: 'Remove'}).click();
    await waitFor(async () => (await info(member))['photo-url'] === null, {message: 'no avatar'});
  });
});
