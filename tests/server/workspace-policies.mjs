// Workspace policy switches (Settings → Security and Uploads): only admins
// invite (or editors too), file uploads on or off with the largest files and
// storage use, and no sharing outside the workspace. The server enforces
// each; only admins change them.
//
//   BOARDS_URL=http://localhost:8731 node tests/server/workspace-policies.mjs
//
// Needs a server with DEV_AUTH=1.
import {BASE, assert, email, ready, run, step, waitFor} from './lib.mjs';
import {boardWrite, join, rejects, user} from './lib-api.mjs';

const data = async (who, w) => (await who.call('account.get-user')).workspaces.find(x => x['workspace-id'] === w).data;

async function attach(who, w, name, size, item) {
  const id = crypto.randomUUID();
  const {parts} = await who.call('attachment.initiate-upload', {'workspace-id': w, 'attachment-id': id, 'content-type': 'text/plain',
    'file-name': name, 'file-size': size, 'num-of-parts': 1, ...(item ? {'item-id': item} : {})});
  await who.put(parts[0].url, Buffer.alloc(size, 65), 'text/plain');
  await who.call('attachment.complete-upload', {'workspace-id': w, 'attachment-id': id});
  return id;
}

// The app in a browser as `who` (a lib-api user), in workspace `w`.
async function open(browser, who, w) {
  const page = await (await browser.newContext({viewport: {width: 1300, height: 860}})).newPage();
  await page.goto(`${BASE}/auth/dev-login?email=${encodeURIComponent(who.email)}&name=${who.name}&next=${encodeURIComponent(`/?workspace=${w}`)}`);
  await ready(page);
  return page;
}

async function openTab(page, tab) {
  const dialog = page.getByRole('dialog', {name: 'Workspace settings'});
  for (let attempt = 0; attempt < 4 && !(await dialog.isVisible()); attempt++) {
    await page.keyboard.press('Escape');
    await page.mouse.click(700, 450);
    await page.keyboard.press('Control+k');
    await page.waitForTimeout(300);
    await page.keyboard.type('Manage people');
    await page.waitForTimeout(300);
    await page.keyboard.press('Enter');
    await dialog.waitFor({timeout: 5000}).catch(() => {});
  }
  await dialog.getByRole('tab', {name: tab}).click();
}

await run('workspace policies', async browser => {
  const ann = user('PolAnn'), bob = user('PolBob'), carl = user('PolCarl'), dora = user('PolDora');
  const w = await ann.workspace('Policies');
  await join(ann, w, bob, 'member');
  const annPage = await open(browser, ann, w);

  await step('by default members invite too, as in the original; only admins change the switches', async () => {
    assert.equal((await data(ann, w))['allow-invites'], 'all');
    await rejects(bob.call('workspace.update', {'workspace-id': w, data: {'allow-invites': 'admin'}}), 403);
    await rejects(ann.call('workspace.update', {'workspace-id': w, data: {owner: 'me'}}), 400);
  });

  await step('an admin restricts invitations to admins (Security), then lets editors invite again', async () => {
    await openTab(annPage, 'Security');
    const row = annPage.locator('[data-wc=admin-only-invites]');
    assert.notEqual(await row.getByRole('switch').getAttribute('aria-checked'), 'true');
    await row.getByRole('switch').click();
    await waitFor(async () => (await data(ann, w))['allow-invites'] === 'admin', {message: 'allow-invites admin'});
    await rejects(bob.call('workspace.invite', {'workspace-id': w, email: email('PolX')}), 403);
    await row.getByRole('switch').click();
    await waitFor(async () => (await data(ann, w))['allow-invites'] === 'all', {message: 'allow-invites all'});
  });

  await step('editors invite as editors or below', async () => {
    const inv = await bob.call('workspace.invite', {'workspace-id': w, email: email('PolNew'), role: 'member'});
    assert.match(inv['invite-url'], /\/invite\//);
    await rejects(bob.call('workspace.invite', {'workspace-id': w, email: email('PolBoss'), role: 'admin'}), 403);
    // Bob sees the invite form; viewers still can't invite.
    const bobPage = await open(browser, bob, w);
    await openTab(bobPage, 'People');
    await bobPage.getByRole('heading', {name: 'Invite people'}).waitFor();
    await join(ann, w, dora, 'viewer');
    await rejects(dora.call('workspace.invite', {'workspace-id': w, email: email('PolY')}), 403);
  });

  await step('uploads: the largest files and storage use; turned off, nobody uploads', async () => {
    const board = boardWrite({title: 'Specs'});
    await ann.write(w, [board.item]);
    await attach(ann, w, 'small.txt', 1000, board.id);
    await attach(bob, w, 'big.txt', 300000, board.id);
    await openTab(annPage, 'File uploads');
    const rows = annPage.locator('[data-wc=upload-row]');
    await waitFor(async () => (await rows.count()) >= 2, {message: 'two files listed'});
    assert.match(await rows.nth(0).innerText(), /Specs[\s\S]*big\.txt[\s\S]*293 KB/);
    assert.match(await annPage.locator('[data-wc=storage-used]').innerText(), /used/);
    await rejects(bob.call('attachment.top-list', {'workspace-id': w}), 403);
    await annPage.locator('[data-wc=allow-uploads]').getByRole('switch').click();
    await waitFor(async () => (await data(ann, w)).attachments['enabled?'] === false, {message: 'uploads off'});
    await rejects(attach(bob, w, 'more.txt', 10, board.id), 403, 'uploads-disabled');
    await annPage.locator('[data-wc=allow-uploads]').getByRole('switch').click();
    await waitFor(async () => (await data(ann, w)).attachments['enabled?'] === true, {message: 'uploads on'});
    await attach(bob, w, 'more.txt', 10, board.id);
  });

  await step('no sharing outside the workspace: guests lose access, no new outside shares or public access', async () => {
    await carl.call('account.get-user'); // Carl has an account (shares go to it).
    const board = boardWrite({title: 'Roadmap'});
    await ann.write(w, [board.item]);
    await ann.call('items.share', {'item-id': board.id, email: carl.email, role: 'viewer'});
    await ann.call('items.set-public-access', {'item-id': board.id, access: 'view'});
    assert.ok((await carl.call('items.sync-shared', {'item-id': board.id})));
    await openTab(annPage, 'Security');
    await annPage.locator('[data-wc=prevent-external-sharing]').getByRole('switch').click();
    await waitFor(async () => (await data(ann, w))['prevent-external-sharing?'] === true, {message: 'sharing blocked'});
    await rejects(carl.call('items.sync-shared', {'item-id': board.id}), 403);
    await rejects(ann.call('items.share', {'item-id': board.id, email: email('PolOut'), role: 'viewer'}), 403, 'external-sharing-disabled');
    await rejects(ann.call('items.set-public-access', {'item-id': board.id, access: 'comment'}), 403, 'external-sharing-disabled');
    // Public access turned on before opens nothing for someone outside.
    const eve = user('PolEve');
    await eve.call('items.open-public', {'item-id': board.id}).catch(() => null);
    await rejects(eve.call('items.sync-shared', {'item-id': board.id}), 403);
    // Members still share with each other.
    await ann.call('items.share', {'item-id': board.id, email: bob.email, role: 'editor'});
    // Turned back on, the guest is back.
    await annPage.locator('[data-wc=prevent-external-sharing]').getByRole('switch').click();
    await waitFor(async () => (await data(ann, w))['prevent-external-sharing?'] === false, {message: 'sharing open'});
    assert.ok(await carl.call('items.sync-shared', {'item-id': board.id}));
  });
});
