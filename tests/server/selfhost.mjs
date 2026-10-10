// A self-hosted server (MODE=selfhost, docs/SELF-HOSTING.md) has what collaboration, teams and
// sign-in need and none of the platform's parts: the client is told so, the platform's actions and
// pages are not there, and the rest works with every feature on.
//
//   MODE=selfhost BIND=127.0.0.1:8852 scripts/dev-server.sh
//   BOARDS_URL=http://localhost:8852 node tests/server/selfhost.mjs
import {BASE, RUN, assert, boardWrite, join, rejects, run, step, user} from './lib-api.mjs';
import {launchBrowser, login, openSettings, closeSettings} from './lib.mjs';
import {sharedSection, sticky} from './audit-lib.mjs';

await run('self-hosted', async () => {
  const config = await (await fetch(`${BASE}/app-config`)).json();
  if (config.mode !== 'selfhost') {
    console.log(`skipped: needs a server with MODE=selfhost (this one is ${config.mode})`);
    return;
  }
  const ann = user('HostAnn'), bob = user('HostBob');
  const w = await ann.workspace();

  await step('the client is told: self-hosted, no billing', async () => {
    assert.equal(config.billing, false);
  });

  await step('the platform\'s actions are not there', async () => {
    for (const [action, params] of [
      ['workspace.get-billing-info', {'workspace-id': w}],
      ['workspace.checkout', {'workspace-id': w, plan: 'teams'}],
      ['account.create-customer-portal-session', {'workspace-id': w}],
      ['workspace.get-ai-credits', {'workspace-id': w}],
      ['workspace.get-usage', {'workspace-id': w}],
      ['ai.usage', {'workspace-id': w}],
      ['account.presign-bug-report', {}],
      ['items.report-abuse', {'parent-id': w, description: 'x'}],
      ['platform.list-workspaces', {}],
    ]) {
      await rejects(ann.call(action, params), 404, 'not-found');
    }
  });

  await step('nor are its pages: the admin page, the Stripe webhook, report uploads', async () => {
    assert.equal((await fetch(`${BASE}/admin`)).status, 404);
    assert.notEqual((await fetch(`${BASE}/stripe/webhook`, {method: 'POST', body: '{}'})).status, 200);
    assert.equal((await fetch(`${BASE}/admin/usage.csv`)).status, 404);
  });

  await step('a workspace has every feature, and no one is a platform admin', async () => {
    const plan = await ann.call('workspace.get-plan-info', {'workspace-id': w});
    assert.equal(plan.billing, false);
    assert.ok(Object.values(plan['plan-features'] ?? {}).every(v => v !== false), JSON.stringify(plan));
    assert.equal((await ann.call('account.get-user'))['platform-admin'], false);
  });

  await step('a workspace can let people join by email domain, not serve itself on a domain', async () => {
    await rejects(ann.call('workspace.create-domain', {'workspace-id': w, domain: `boards.${RUN}.selfhost-test.dev`, kind: 'host'}), 400);
    const joined = await ann.call('workspace.create-domain', {'workspace-id': w, domain: `${RUN}.selfhost-test.dev`, kind: 'join'});
    assert.equal(joined.kind, 'join');
  });

  await step('collaboration and teams work: invite, private team, a shared board', async () => {
    await join(ann, w, bob, 'member');
    const team = await ann.call('team.create', {'workspace-id': w, name: 'Design', 'private?': true});
    assert.ok(team['team-id'], JSON.stringify(team));
    const section = await sharedSection(ann, w);
    const board = boardWrite({parent: section, title: 'Shared'});
    await ann.write(w, [board.item]);
    const note = sticky(board.id, 'hello');
    await bob.call('items.sync', {'workspace-id': w, since: 0, items: [note]});
    const listed = await ann.call('items.list', {'parent-id': board.id});
    assert.equal(listed.length, 1);
  });

  await step('the settings leave out billing and usage, the help menu reporting', async () => {
    const browser = await launchBrowser();
    try {
      const {page} = await login(browser, 'HostCat');
      const dialog = await openSettings(page);
      const text = await dialog.textContent();
      for (const tab of ['People', 'Teams', 'Sign-in', 'Domains']) assert.ok(text.includes(tab), `the ${tab} tab: ${text.slice(0, 400)}`);
      for (const tab of ['Billing', 'Usage']) assert.ok(!text.includes(tab), `no ${tab} tab: ${text.slice(0, 400)}`);
      await closeSettings(page);
      await page.keyboard.press('Control+k');
      await page.waitForTimeout(300);
      await page.keyboard.type('Report an issue');
      await page.waitForTimeout(300);
      const menu = await page.locator('[data-wc="command-menu"]').textContent();
      assert.ok(!menu.includes('Report an issue'), menu.slice(0, 300));
    } finally {
      await browser.close();
    }
  });
});
