// Per-workspace usage and cost: the meters (storage, egress, realtime editor
// time and sockets, email), the platform admin's cost, revenue and margin
// table with its CSV and unit costs, and the workspace's own Usage page
// (owners and admins; no internal costs there).
//
//   BOARDS_URL=http://localhost:8731 node tests/server/usage.mjs
//
// Needs a server with DEV_AUTH=1 (GET /auth/dev-usage writes the meters now)
// and PLATFORM_ADMINS including OWNER_EMAIL (default owner@example.com).
import {join, rejects, uploadPng, user} from './lib-api.mjs';
import {BASE, assert, openSettings, run, step, waitFor} from './lib.mjs';

const ADMIN = process.env.OWNER_EMAIL || 'owner@example.com';
const flush = async () => assert.equal((await fetch(`${BASE}/auth/dev-usage`)).status, 200, 'GET /auth/dev-usage needs DEV_AUTH=1');
const bytes = Buffer.alloc(300 * 1024, 7);

await run('usage', async browser => {
  const ann = user('UseAnn'), bob = user('UseBob');
  const name = `Usage ${Date.now().toString(36)}`;
  const w = await ann.workspace(name);
  await join(ann, w, bob, 'viewer');
  let page, billing;

  await step('storage and egress: an upload counts its size; each download counts', async () => {
    const id = await uploadPng(ann, w, bytes);
    for (let i = 0; i < 2; i++) {
      const res = await ann.get(`/assets/${id}`);
      assert.equal(res.status, 200);
      assert.equal((await res.arrayBuffer()).byteLength, bytes.length);
    }
    await flush();
    const u = await ann.call('workspace.get-usage', {'workspace-id': w});
    assert.equal(u.storage.used, bytes.length);
    assert.ok(u['egress-bytes'] >= 2 * bytes.length, `egress ${u['egress-bytes']}`);
    assert.deepEqual([u.editors, u['free-members']], [1, 1], 'the viewer is free');
    billing = u.billing;
    if (billing) assert.deepEqual([u.plan, u.seats, u.lapsed, u.billed['month-cents']], ['trial', 3, null, 0], 'a trial: 3 seats, no charge');
    assert.ok(u.trend.some(d => d['storage-bytes'] === bytes.length), JSON.stringify(u.trend));
    // Viewers don't see it.
    await rejects(bob.call('workspace.get-usage', {'workspace-id': w}), 403);
  });

  await step('realtime and email: an open page counts editor time and sockets; an invitation counts an email', async () => {
    const ctx = await browser.newContext({viewport: {width: 1300, height: 860}});
    page = await ctx.newPage();
    await page.goto(`${BASE}/auth/dev-login?email=${encodeURIComponent(ann.email)}&name=UseAnn&next=${encodeURIComponent('/?workspace=' + w)}`);
    await page.waitForFunction(() => window.__boards?.connected(), null, {timeout: 20000});
    await ann.call('workspace.invite', {'workspace-id': w, email: `use-friend-${Date.now()}@test.dev`, role: 'viewer'});
    await page.waitForTimeout(2500);
    await flush();
  });

  let row;
  await step('the platform admin sees cost, revenue and margin per workspace, with totals', async () => {
    const admin = user('x');
    admin.call = async (action, params = {}) => {
      const res = await fetch(`${BASE}/api/${action}`, {method: 'POST', headers: {'x-dev-user': ADMIN, 'content-type': 'application/json'}, body: JSON.stringify({params})});
      const body = await res.json();
      if (!res.ok) throw Object.assign(new Error(`${action}: ${res.status}`), {status: res.status});
      return body;
    };
    const t = await admin.call('platform.usage-costs');
    row = t.rows.find(r => r['workspace-id'] === w);
    assert.ok(row, 'the workspace is listed');
    assert.ok(row['storage-gb-days'] > 0 && row['egress-gb'] > 0, JSON.stringify(row));
    assert.ok(row['editor-hours'] > 0, `editor-hours ${row['editor-hours']}`);
    assert.ok(row['peak-sockets'] >= 1);
    assert.ok(row.emails >= 1, `emails ${row.emails}`);
    assert.equal(row.editors, 1);
    assert.ok(row.cost > 0 && row.revenue === 0 && row.margin < 0, "a trial costs a little and pays nothing");
    assert.ok(Object.keys(row['cost-parts']).includes('overhead'));
    assert.ok(t.totals.cost >= row.cost);
    // Unit costs: an admin's setting changes the estimate; null goes back to the default.
    const before = row.cost;
    await admin.call('platform.set-cost-units', {units: {'storage-gb-month': 1000}});
    const dearer = (await admin.call('platform.usage-costs')).rows.find(r => r['workspace-id'] === w);
    assert.ok(dearer.cost > before, `${dearer.cost} > ${before}`);
    await admin.call('platform.set-cost-units', {units: {'storage-gb-month': null}});
    assert.equal((await admin.call('platform.get-cost-units')).units['storage-gb-month'], 0.0102);
    await rejects(ann.call('platform.usage-costs'), 403);
  });

  await step('the CSV export: a row per workspace, totals; text that looks like a formula is defused', async () => {
    const evil = await ann.call('workspace.create', {name: '=HYPERLINK("x")'});
    const res = await fetch(`${BASE}/admin/usage.csv`, {headers: {'x-dev-user': ADMIN}});
    assert.equal(res.status, 200);
    assert.match(res.headers.get('content-type'), /text\/csv/);
    const text = await res.text();
    assert.ok(text.startsWith('workspace-id,name,plan,editors,storage-gb-days'), text.slice(0, 80));
    assert.ok(text.includes(`${w},${name},trial,1,`));
    assert.ok(text.includes(`${evil['workspace-id']},"'=HYPERLINK(""x"")",`), 'quoted, with a leading apostrophe');
    assert.match(text.trim().split('\n').at(-1), /^total,/);
    assert.equal((await fetch(`${BASE}/admin/usage.csv`, {headers: {'x-dev-user': ann.email}})).status, 403);
  });

  await step('Settings → Usage shows the workspace its use and bill, not our costs', async () => {
    const dialog = await openSettings(page, 'Workspace settings');
    await dialog.getByRole('tab', {name: 'Usage'}).click();
    const usage = page.locator('[data-wc=usage-settings]');
    await usage.getByText('Usage this month').waitFor();
    await usage.getByText('Storage', {exact: true}).waitFor();
    await usage.getByText(/0\.00 GB/).first().waitFor();
    await usage.getByText('AI credits').waitFor();
    await usage.getByText(/1 viewers and commenters \(free\)/).waitFor();
    await usage.locator('[data-wc=usage-trend]').waitFor();
    if (billing) {
      await usage.getByText('1 of 3 seats').waitFor();
      await usage.getByText('Trial: no charge').waitFor();
    }
    assert.equal(await usage.getByText(/margin|cost/i).count(), 0, 'no internal costs');
  });

  await step('the admin page\'s Costs tab lists it with a CSV link', async () => {
    const ctx = await browser.newContext({viewport: {width: 1400, height: 900}});
    const admin = await ctx.newPage();
    await admin.goto(`${BASE}/auth/dev-login?email=${encodeURIComponent(ADMIN)}&next=${encodeURIComponent('/admin#costs')}`);
    await admin.locator(`[data-cost-row="${w}"]`).waitFor();
    assert.match(await admin.locator(`[data-cost-row="${w}"]`).innerText(), new RegExp(name));
    assert.match(await admin.getByRole('link', {name: 'Download CSV'}).getAttribute('href'), /^\/admin\/usage\.csv\?month=\d{4}-\d{2}$/);
    await admin.getByLabel('storage, per GB-month').waitFor();
    await ctx.close();
  });
});
