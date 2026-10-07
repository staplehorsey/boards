// The Platform admin page (/admin) for the people who run the server
// (PLATFORM_ADMINS): it lists every workspace with plan, members and status;
// comps a plan; suspends a workspace (nobody can open it) and unsuspends it;
// its Reports tab lists bug and abuse reports (tests/server/reports.mjs has
// the rest). Others get a 403.
//
//   BOARDS_URL=http://localhost:8711 node tests/server/platform-admin.mjs
//
// Needs a server with AUTH=builtin and PLATFORM_ADMINS including the owner
// (OWNER_EMAIL, default owner@example.com; OWNER_PASSWORD default
// owner-pass-1; first-run setup runs when the server has no account).
import {assert, run, step} from './lib.mjs';

const BASE = process.env.BOARDS_URL || 'http://localhost:8080';
const owner = {name: 'Olive', email: process.env.OWNER_EMAIL || 'owner@example.com', password: process.env.OWNER_PASSWORD || 'owner-pass-1'};
const post = (page, path, body) => page.evaluate(async ([path, body]) => {
  const r = await fetch(path, {method: 'POST', headers: {'content-type': 'application/json'}, body: JSON.stringify(body)});
  return {status: r.status, body: await r.json().catch(() => null)};
}, [path, body]);
const api = (page, action, params = {}) => post(page, `/api/${action}`, {params});

await run('platform admin', async browser => {
  const fresh = async () => (await browser.newContext({viewport: {width: 1300, height: 860}})).newPage();
  const admin = await fresh();
  const other = await fresh();
  const tag = Date.now().toString(36);
  const otherName = `Acme ${tag}`;
  let acme;

  await step('the owner (a platform admin) and someone else with their own workspace', async () => {
    await admin.goto(`${BASE}/healthz`);
    const config = await admin.evaluate(async () => (await fetch('/app-config')).json());
    const r = config['setup-needed'] ? await post(admin, '/auth/setup', owner) : await post(admin, '/auth/password', owner);
    assert.equal(r.status, 200, JSON.stringify(r.body));
    const me = await api(admin, 'account.get-user');
    assert.equal(me.body['platform-admin'], true, 'PLATFORM_ADMINS must include ' + owner.email);
    const workspace = me.body.workspaces[0]['workspace-id'];
    const email = `acme-${tag}@example.com`;
    const inv = await api(admin, 'workspace.invite', {'workspace-id': workspace, email});
    const token = inv.body['invite-url'].split('/').pop();
    await other.goto(`${BASE}/healthz`);
    assert.equal((await post(other, '/auth/signup', {token, name: 'Ace', password: 'acme-password'})).status, 200);
    acme = (await api(other, 'workspace.create', {name: otherName})).body['workspace-id'];
    assert.equal((await api(other, 'account.get-user')).body['platform-admin'], false);
  });

  await step('others get a 403 from the page and its actions', async () => {
    const res = await other.goto(`${BASE}/admin`);
    assert.equal(res.status(), 403);
    assert.equal((await api(other, 'platform.list-workspaces')).status, 403);
  });

  await step('the workspace menu links to the page, which lists every workspace', async () => {
    await admin.goto(`${BASE}/`);
    await admin.waitForFunction(() => window.__boards?.connected(), null, {timeout: 20000});
    await admin.getByRole('button', {name: 'Workspace menu'}).click();
    await admin.getByRole('menuitem', {name: 'Platform admin'}).click();
    await admin.waitForURL(`${BASE}/admin`);
    await admin.getByRole('heading', {name: 'Platform admin'}).waitFor();
    await admin.getByLabel('Filter workspaces').fill(tag);
    const row = admin.locator(`tr[data-workspace="${acme}"]`);
    await row.waitFor();
    assert.match(await row.innerText(), new RegExp(`${otherName}[\\s\\S]*acme-${tag}@example.com[\\s\\S]*Trial[\\s\\S]*Active`));
  });

  const row = () => admin.locator(`tr[data-workspace="${acme}"]`);

  await step('comp the Teams plan', async () => {
    await row().getByLabel(`Plan for ${otherName}`).selectOption('teams');
    await row().getByRole('button', {name: 'Set plan'}).click();
    await row().getByText('Comped').waitFor();
    const plan = (await api(other, 'workspace.get-plan-info', {'workspace-id': acme})).body;
    assert.equal(plan.comped, true);
    assert.equal(plan.status, 'active');
    await row().getByRole('button', {name: 'Back to Stripe'}).click();
    await row().getByText('Comped').waitFor({state: 'detached'});
  });

  await step('a custom (Enterprise) plan, by hand without Stripe: seats, price and note', async () => {
    const answers = ['300', '30000', 'Invoice yearly, SLA'];
    const onDialog = d => d.accept(answers.shift());
    admin.on('dialog', onDialog);
    await row().getByLabel(`Plan for ${otherName}`).selectOption('custom');
    await row().getByRole('button', {name: 'Set plan'}).click();
    await row().getByText(/300 seats, \$30000\.00\/yr · Invoice yearly, SLA/).waitFor();
    admin.off('dialog', onDialog);
    const listed = (await api(admin, 'platform.list-workspaces')).body.workspaces.find(w => w['workspace-id'] === acme);
    assert.deepEqual([listed.plan, listed.custom.seats, listed.custom['price-cents']], ['custom', 300, 3000000]);
  });

  await step('suspend: nobody can open the workspace; unsuspend: back to normal', async () => {
    await other.goto(`${BASE}/?workspace=${acme}`);
    await other.waitForFunction(() => window.__boards?.connected(), null, {timeout: 20000});
    assert.equal(await other.evaluate(() => window.__boards.workspaceId()), acme);
    admin.once('dialog', d => d.accept('Unpaid invoices'));
    await row().getByRole('button', {name: 'Suspend'}).click();
    await row().getByText('Suspended').waitFor();
    await row().getByText('Unpaid invoices').waitFor();
    const sync = await api(other, 'items.sync', {'workspace-id': acme, since: 0});
    assert.equal(sync.status, 403);
    assert.equal(sync.body.error, 'workspace-suspended');
    const mine = (await api(other, 'account.get-user')).body.workspaces.find(w => w['workspace-id'] === acme);
    assert.equal(mine.suspended, true);
    // Reopening the app lands in their other workspace.
    await other.goto(`${BASE}/?workspace=${acme}`);
    await other.waitForFunction(() => window.__boards?.connected(), null, {timeout: 20000});
    assert.notEqual(await other.evaluate(() => window.__boards.workspaceId()), acme);
    await row().getByRole('button', {name: 'Unsuspend'}).click();
    await row().getByText('Active').waitFor();
    assert.equal((await api(other, 'items.sync', {'workspace-id': acme, since: 0})).status, 200);
  });

  await step('reports: someone sends one; only the admin reads it, on the Reports tab', async () => {
    const tag2 = Date.now().toString(36);
    const pre = await api(other, 'account.presign-bug-report');
    assert.equal(pre.status, 200);
    assert.equal((await post(other, pre.body['upload-url'], {})).status, 405, 'the snapshot goes up with PUT');
    const sent = await api(other, 'account.notify-bug-report', {url: pre.body.url, description: `Broken ${tag2}`});
    assert.equal(sent.status, 200);
    for (const action of ['platform.list-reports', 'platform.get-report', 'platform.update-report']) {
      assert.equal((await api(other, action, {'report-id': pre.body.url.split('/')[3]})).status, 403, action);
    }
    const list = await api(admin, 'platform.list-reports', {kind: 'bug', status: 'new'});
    const report = list.body.reports.find(r => r.description === `Broken ${tag2}`);
    assert.ok(report);
    await admin.goto(`${BASE}/admin`);
    await admin.getByRole('tab', {name: /Reports/}).click();
    await admin.locator(`tr[data-report="${report['report-id']}"]`).click();
    await admin.locator('#report-detail').getByRole('button', {name: 'Mark resolved'}).click();
    await admin.locator(`tr[data-report="${report['report-id']}"]`).waitFor({state: 'detached'});
    assert.equal((await api(admin, 'platform.get-report', {'report-id': report['report-id']})).body.status, 'resolved');
  });
});
