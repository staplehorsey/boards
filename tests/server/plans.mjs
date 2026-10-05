// Plans and limits, against a server with billing on (BILLING=on, and
// PLATFORM_ADMINS=admin@test.dev to comp a plan): a workspace without a paid
// plan can create 50 board objects a month and upload files up to 10 MB; at
// the limit the toolbar's tools are disabled with a note about upgrading, the
// board stops taking objects, and a paid plan lifts the limit.
//
//   BOARDS_URL=http://localhost:8298 node tests/server/plans.mjs
import {BASE, api, assert, login, objects, run, step, tool, waitFor} from './lib.mjs';

const addStickies = async (token, boardId, n, tag) => {
  const res = await fetch(`${BASE}/mcp`, {method: 'POST',
    headers: {'content-type': 'application/json', authorization: `Bearer ${token}`},
    body: JSON.stringify({jsonrpc: '2.0', id: 1, method: 'tools/call',
      params: {name: 'add_objects', arguments: {board_id: boardId,
        objects: Array.from({length: n}, (_, i) => ({type: 'sticky', x: 100 + (i % 10) * 220, y: 100 + Math.floor(i / 10) * 220, text: `${tag} ${i}`}))}}})});
  return (await res.json());
};

await run('plans', async browser => {
  const alice = await login(browser, 'Alice');
  const workspaceId = await alice.page.evaluate(() => window.__boards.workspaceId());
  const boardId = await alice.page.evaluate(() => window.__boards.selectedId());
  await alice.page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
  const {token} = await api(alice.page, 'account.create-api-token', {name: 'limits'});

  await step('a free workspace has the original\'s limit and smaller uploads', async () => {
    const info = await api(alice.page, 'workspace.get-plan-info', {'workspace-id': workspaceId});
    assert.equal(info.plan, 'free');
    assert.deepEqual(info.limits, {object: {used: 0, limit: 50}});
    assert.equal(info['plan-features']['attachment-size-limit'], 10);
    await assert.rejects(api(alice.page, 'attachment.initiate-upload', {
      'workspace-id': workspaceId, 'attachment-id': crypto.randomUUID(), 'content-type': 'application/zip',
      'file-name': 'big.zip', 'file-size': 11 * 1024 * 1024, 'num-of-parts': 2}), /413/);
    const user = await api(alice.page, 'account.get-user');
    assert.equal(user.workspaces[0].limits.object.limit, 50);
  });

  await step('the 50th object is the last; the toolbar says why the tools are off', async () => {
    const added = await addStickies(token, boardId, 50, 'Note');
    assert.ok(!added.result?.isError, JSON.stringify(added));
    await waitFor(async () => (await objects(alice.page)).filter(o => !o.deleted).length >= 50, {message: '50 objects at Alice'});
    const refused = await addStickies(token, boardId, 1, 'One too many');
    assert.ok(refused.result?.isError || refused.error, 'the 51st is refused: ' + JSON.stringify(refused).slice(0, 300));
    const info = await api(alice.page, 'workspace.get-plan-info', {'workspace-id': workspaceId});
    assert.deepEqual(info.limits, {object: {used: 50, limit: 50}});
    // The page learns the limit from its account, then every tool is off.
    await alice.page.reload();
    await waitFor(() => alice.page.evaluate(() => window.__boards?.connected()), {message: 'Alice back'});
    await alice.page.getByRole('button', {name: 'Close sidebar', exact: true}).click();
    await alice.page.waitForTimeout(500);
    // The Sticky note tool sits near the top of the toolbar.
    await alice.page.screenshot({path: 'target/server-tests/plans-limit.png'});
    await alice.page.locator('[aria-label="Sticky note"]').first().hover();
    await alice.page.waitForTimeout(500);
    const text = await alice.page.locator('#tooltip-layer').innerText();
    assert.match(text, /Free object limit reached\. Upgrade to create unlimited board objects\./);
    assert.match(text, /Upgrade plan/);
  });

  await step('the server refuses an object written past the limit, whatever the client', async () => {
    // The write is refused by the server (a client bypassing the disabled tools).
    const refused = await alice.page.evaluate(async ([workspaceId]) => {
      const res = await fetch('/api/items.sync', {method: 'POST', credentials: 'same-origin',
        headers: {'content-type': 'application/json'},
        body: JSON.stringify({params: {'workspace-id': workspaceId, since: 0, items: [{
          'item-id': crypto.randomUUID(), 'item-type': 'object', 'parent-id': window.__boards.selectedId(), data: '["^ "]'}]}})});
      return {status: res.status, body: await res.json()};
    }, [workspaceId]);
    assert.equal(refused.status, 402);
    assert.equal(refused.body.error, 'object-limit-reached');
  });

  await step('a paid plan lifts the limit', async () => {
    // The platform admin is admin@test.dev.
    const adminCtx = await browser.newContext();
    const page = await adminCtx.newPage();
    await page.goto(`${BASE}/auth/dev-login?email=admin%40test.dev&name=Admin&next=/`);
    await page.waitForFunction(() => window.__boards?.connected(), null, {timeout: 20000});
    await api(page, 'platform.comp-plan', {'workspace-id': workspaceId, plan: 'teams'});
    const info = await api(alice.page, 'workspace.get-plan-info', {'workspace-id': workspaceId});
    assert.equal(info.plan, 'teams');
    assert.deepEqual(info.limits, {});
    const added = await addStickies(token, boardId, 5, 'More');
    assert.ok(!added.result?.isError, JSON.stringify(added));
    await adminCtx.close();
  });
});
