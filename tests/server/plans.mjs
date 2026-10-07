// Plans and limits, against a server with billing on (BILLING=on, and
// PLATFORM_ADMINS=admin@test.dev to comp a plan), for the chosen pricing
// (docs/PRICING.md): boards and their objects are unlimited on every plan;
// Free has 10 MB files and 1 GB; a paid plan has 64 MB files and 10 GB per
// editor.
//
//   BOARDS_URL=http://localhost:8732 node tests/server/plans.mjs
import {BASE, api, assert, login, objects, run, step, waitFor} from './lib.mjs';

const addStickies = async (token, boardId, n, tag) => {
  const res = await fetch(`${BASE}/mcp`, {method: 'POST',
    headers: {'content-type': 'application/json', authorization: `Bearer ${token}`},
    body: JSON.stringify({jsonrpc: '2.0', id: 1, method: 'tools/call',
      params: {name: 'add_objects', arguments: {board_id: boardId,
        objects: Array.from({length: n}, (_, i) => ({type: 'sticky', x: 100 + (i % 10) * 220, y: 100 + Math.floor(i / 10) * 220, text: `${tag} ${i}`}))}}})});
  return (await res.json());
};
const upload = (page, workspaceId, size) => api(page, 'attachment.initiate-upload', {
  'workspace-id': workspaceId, 'attachment-id': crypto.randomUUID(), 'content-type': 'application/zip',
  'file-name': 'big.zip', 'file-size': size, 'num-of-parts': 2});

await run('plans', async browser => {
  const alice = await login(browser, 'Alice');
  const workspaceId = await alice.page.evaluate(() => window.__boards.workspaceId());
  const boardId = await alice.page.evaluate(() => window.__boards.selectedId());
  const {token} = await api(alice.page, 'account.create-api-token', {name: 'limits'});

  await step('Free: no limit on objects; 10 MB files and 1 GB', async () => {
    const info = await api(alice.page, 'workspace.get-plan-info', {'workspace-id': workspaceId});
    assert.equal(info.plan, 'free');
    assert.deepEqual(info.limits, {});
    assert.equal(info['plan-features']['attachment-size-limit'], 10);
    assert.equal(info['storage-limit'], 1024 ** 3);
    await assert.rejects(upload(alice.page, workspaceId, 11 * 1024 * 1024), /413/);
    const added = await addStickies(token, boardId, 60, 'Note');
    assert.ok(!added.result?.isError, JSON.stringify(added));
    await waitFor(async () => (await objects(alice.page)).filter(o => !o.deleted).length >= 60, {message: '60 objects at Alice'});
  });

  await step('a paid plan: 64 MB files and 10 GB per editor', async () => {
    // The platform admin is admin@test.dev (or owner@example.com).
    const adminCtx = await browser.newContext();
    const page = await adminCtx.newPage();
    const admin = process.env.PLATFORM_ADMIN || 'admin@test.dev';
    await page.goto(`${BASE}/auth/dev-login?email=${encodeURIComponent(admin)}&name=Admin&next=/`);
    await page.waitForFunction(() => window.__boards?.connected(), null, {timeout: 20000});
    await api(page, 'platform.comp-plan', {'workspace-id': workspaceId, plan: 'teams'});
    const info = await api(alice.page, 'workspace.get-plan-info', {'workspace-id': workspaceId});
    assert.equal(info.plan, 'teams');
    assert.equal(info['storage-limit'], 10 * 1024 ** 3);
    await upload(alice.page, workspaceId, 11 * 1024 * 1024);
    await adminCtx.close();
  });
});
