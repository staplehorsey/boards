// Bug and abuse reports: Report an issue (help menu or command menu) sends a
// description and a gzipped snapshot of the app state; Report... on a board
// shared from another workspace offers Report content (abuse). Only Platform
// admins read reports (platform.list-reports, get-report, update-report and
// the snapshot download), on the admin page's Reports tab; reporting is rate
// limited per person.
//
//   BOARDS_URL=http://localhost:8731 node tests/server/reports.mjs
//
// Needs DEV_AUTH=1 and PLATFORM_ADMINS including ADMIN_EMAIL (default
// owner@example.com), who signs in as a development user here.
import {gunzipSync} from 'node:zlib';
import {BASE, api, assert, email, login, run, step, waitFor} from './lib.mjs';

const ADMIN = process.env.ADMIN_EMAIL || 'owner@example.com';

// A service call as a development user (the x-dev-user header): {status, body}.
async function as(who, action, params = {}) {
  const res = await fetch(`${BASE}/api/${action}`, {method: 'POST',
    headers: {'x-dev-user': who, 'content-type': 'application/json'}, body: JSON.stringify({params})});
  return {status: res.status, body: await res.json().catch(() => null)};
}

await run('reports', async browser => {
  const ann = await login(browser, 'Ann');
  const tag = Date.now().toString(36);
  let bug, abuse;

  await step('Report an issue in the help menu sends a description with a state snapshot', async () => {
    const {page} = ann;
    await page.getByRole('button', {name: 'Help & feedback'}).click();
    await page.getByRole('menuitem', {name: 'Report an issue'}).click();
    const dialog = page.getByRole('dialog', {name: 'Report an issue'});
    await dialog.waitFor();
    await dialog.getByText('A snapshot of the current screen you are in').waitFor();
    assert.equal(await dialog.getByRole('checkbox').isChecked(), true, 'support access is offered, on');
    await dialog.getByPlaceholder('Please describe the issue...').fill(`The board flickers ${tag}`);
    await dialog.getByRole('button', {name: 'Submit'}).click();
    await dialog.getByText('✔ Thanks!').waitFor();
    await dialog.waitFor({state: 'detached', timeout: 5000});

    const list = await as(ADMIN, 'platform.list-reports', {kind: 'bug'});
    assert.equal(list.status, 200, JSON.stringify(list.body));
    bug = list.body.reports.find(r => r.description === `The board flickers ${tag}`);
    assert.ok(bug, 'the report is listed');
    assert.equal(bug.status, 'new');
    assert.equal(bug['reporter-email'], email('Ann'));
    assert.equal(bug['allow-support-access?'], true);
    assert.ok(bug['workspace-name'], 'the workspace the reporter was in');
    assert.match(bug.context['user-agent'], /Chrome|Mozilla/);
    assert.ok(bug['state-size'] > 0, 'the snapshot was uploaded');
  });

  await step('the snapshot downloads for a platform admin only', async () => {
    const res = await fetch(`${BASE}${bug['state-url']}`, {headers: {'x-dev-user': ADMIN}});
    assert.equal(res.status, 200);
    const edn = gunzipSync(Buffer.from(await res.arrayBuffer())).toString('utf8');
    assert.match(edn, new RegExp(`:description "The board flickers ${tag}"`));
    assert.match(edn, /:user-agent "/);
    assert.match(edn, /:events \[/);
    const other = await fetch(`${BASE}${bug['state-url']}`, {headers: {'x-dev-user': email('Ann')}});
    assert.equal(other.status, 404, 'the reporter can\'t read it back');
  });

  await step('only platform admins read and change reports', async () => {
    for (const [action, params] of [['platform.list-reports', {}], ['platform.get-report', {'report-id': bug['report-id']}],
      ['platform.update-report', {'report-id': bug['report-id'], status: 'resolved'}]]) {
      assert.equal((await as(email('Ann'), action, params)).status, 403, action);
    }
    // A report upload link works once, and a report is sent only by its reporter.
    const pre = await as(email('Ann'), 'account.presign-bug-report');
    assert.equal(pre.status, 200);
    const put = u => fetch(`${BASE}${u}`, {method: 'PUT', headers: {'content-type': 'application/edn'}, body: 'x'});
    assert.equal((await put(pre.body['upload-url'])).status, 200);
    assert.equal((await put(pre.body['upload-url'])).status, 403, 'the link is used up');
    assert.equal((await as(email('Zed'), 'account.notify-bug-report', {url: pre.body.url, description: 'not mine'})).status, 404);
    assert.equal((await as(email('Ann'), 'account.notify-bug-report', {url: pre.body.url, description: 'second'})).status, 200);
  });

  await step('Report... on a board shared from another workspace reports its content', async () => {
    const bob = await login(browser, 'Bob');
    const boardId = await bob.page.evaluate(() => window.__boards.selectedId());
    await api(bob.page, 'items.share', {'item-id': boardId, email: email('Ann'), role: 'viewer'});
    await ann.page.goto(`${BASE}/?item=${boardId}`);
    await waitFor(() => ann.page.evaluate(() => window.__boards?.connected()), {message: 'Ann on the shared board'});
    await ann.page.getByRole('button', {name: 'Help & feedback'}).click();
    await ann.page.getByRole('menuitem', {name: 'Report...'}).click();
    const chooser = ann.page.getByRole('dialog', {name: 'Report a problem'});
    await chooser.getByText('Report content').click();
    const dialog = ann.page.getByRole('dialog', {name: 'Report content'});
    await dialog.getByPlaceholder('I would like to report this because...').fill(`Phishing ${tag}`);
    await dialog.getByRole('button', {name: 'Send'}).click();
    const thanks = ann.page.getByRole('dialog', {name: 'Thanks for the heads up!'});
    await thanks.waitFor();
    await thanks.getByRole('button', {name: 'Done'}).click();
    await thanks.waitFor({state: 'detached'});

    const list = await as(ADMIN, 'platform.list-reports', {kind: 'abuse', status: 'new'});
    abuse = list.body.reports.find(r => r.description === `Phishing ${tag}`);
    assert.ok(abuse, 'the abuse report is listed');
    assert.equal(abuse['item-id'], boardId);
    const detail = (await as(ADMIN, 'platform.get-report', {'report-id': abuse['report-id']})).body;
    assert.equal(detail.item.title, detail.context['item-title']);
    assert.match(detail['workspace-name'], /Bob/);

    // Someone the board isn't shared with can't report it (it reads as not found).
    assert.equal((await as(email('Carl'), 'items.report-abuse', {'parent-id': boardId, description: 'x'})).status, 404);
  });

  await step('the admin page lists reports by kind and status and marks them triaged or resolved', async () => {
    const admin = await (await browser.newContext({viewport: {width: 1300, height: 860}})).newPage();
    await admin.goto(`${BASE}/auth/dev-login?email=${encodeURIComponent(ADMIN)}&next=${encodeURIComponent('/admin#reports')}`);
    await admin.getByRole('tab', {name: /Reports/}).waitFor();
    const row = admin.locator(`tr[data-report="${abuse['report-id']}"]`);
    await row.click();
    const detail = admin.locator('#report-detail');
    await detail.getByText(`Phishing ${tag}`).waitFor();
    await detail.getByText('Reported item').waitFor();
    await detail.getByLabel('Note (admins only)').fill('Looked at it');
    await detail.getByRole('button', {name: 'Mark triaged'}).click();
    // Triaged reports leave the New list.
    await row.waitFor({state: 'detached'});
    await admin.getByLabel('Status').selectOption('triaged');
    await row.click();
    await detail.getByRole('button', {name: 'Mark resolved'}).click();
    await row.waitFor({state: 'detached'});
    const done = (await as(ADMIN, 'platform.get-report', {'report-id': abuse['report-id']})).body;
    assert.equal(done.status, 'resolved');
    assert.equal(done.note, 'Looked at it');
    assert.equal(done['handled-by'], ADMIN);
    await admin.getByLabel('Kind').selectOption('bug');
    await admin.getByLabel('Status').selectOption('new');
    await admin.locator(`tr[data-report="${bug['report-id']}"]`).waitFor();
    assert.equal(await admin.locator(`tr[data-report="${abuse['report-id']}"]`).count(), 0);
  });

  await step('reporting is rate limited per person', async () => {
    let limited = null;
    for (let i = 0; i < 8 && !limited; i++) {
      const r = await as(email('Ann'), 'account.presign-bug-report');
      if (r.status === 429) limited = r;
      else assert.equal(r.status, 200);
    }
    assert.ok(limited, 'a burst of reports is refused');
    assert.equal(limited.body.error, 'rate-limited');
    // Others can still report.
    assert.equal((await as(email('Dot'), 'account.presign-bug-report')).status, 200);
  });
});
