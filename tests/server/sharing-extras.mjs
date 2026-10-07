// The rest of sharing: a guest leaves a board shared with them
// (guests.leave-item), and a workspace turns public link access off
// (workspace.set-link-access): no new links, existing ones stop working at
// once (open sockets too), and on again they work as before.
//
//   BOARDS_URL=http://localhost:8850 node tests/server/sharing-extras.mjs
import WebSocket from 'ws';
import {BASE, assert, boardWrite, join, rejects, run, step, user} from './lib-api.mjs';

const ip = () => `10.${Math.floor(Math.random() * 250)}.${Math.floor(Math.random() * 250)}.${Math.floor(Math.random() * 250)}`;
// Opens a share link without an account; answers the response and a caller with the visitor's cookie.
async function visit(url) {
  const res = await fetch(url.replace(/^https?:\/\/[^/]+/, BASE), {redirect: 'manual', headers: {'x-forwarded-for': ip()}});
  const cookie = res.headers.get('set-cookie')?.split(';')[0];
  return {res, cookie, call: async (action, params = {}) => {
    const r = await fetch(`${BASE}/api/${action}`, {method: 'POST', body: JSON.stringify({params}),
      headers: {'content-type': 'application/json', cookie}});
    const body = await r.json().catch(() => null);
    if (!r.ok) throw Object.assign(new Error(`${action}: ${r.status} ${JSON.stringify(body)}`), {status: r.status, body});
    return body;
  }};
}

await run('sharing extras', async () => {
  const ann = user('ExtraAnn'), bo = user('ExtraBo'), mia = user('ExtraMia');
  const w = await ann.workspace();
  await join(ann, w, mia, 'member');
  const board = boardWrite({title: 'Shared plan'});
  await ann.write(w, [board.item]);

  await step('a guest leaves a board shared with them, and loses it', async () => {
    await bo.call('account.get-user'); // Bo has an account before it's shared with them.
    await ann.call('items.share', {'item-id': board.id, email: bo.email, role: 'editor'});
    assert.equal((await bo.call('items.sync-shared', {'item-id': board.id})).role, 'member');
    assert.ok((await bo.call('items.list-shared-with-me')).some(i => i['item-id'] === board.id));
    await bo.call('guests.leave-item', {'item-id': board.id});
    await rejects(bo.call('items.sync-shared', {'item-id': board.id}), 403);
    assert.ok(!(await bo.call('items.list-shared-with-me')).some(i => i['item-id'] === board.id));
    await rejects(bo.call('guests.leave-item', {'item-id': board.id}), 404);
    // A member of the workspace has nothing to leave.
    await rejects(mia.call('guests.leave-item', {'item-id': board.id}), 400);
  });

  await step('a visitor leaves a link they opened', async () => {
    const link = await ann.call('items.share', {'item-id': board.id, role: 'viewer'});
    const v = await visit(link.url);
    assert.equal((await v.call('items.sync-shared', {'item-id': board.id})).role, 'viewer');
    await v.call('guests.leave-item', {'item-id': board.id});
    await rejects(v.call('items.sync-shared', {'item-id': board.id}), 403);
    await ann.call('items.unshare', {'share-id': link['share-id']});
  });

  await step('public link access off: no new links, the old ones stop at once, sockets too', async () => {
    assert.equal((await mia.call('workspace.get-link-access', {'workspace-id': w}))['workspace-external-links'], 'allowed');
    await rejects(mia.call('workspace.set-link-access', {'workspace-id': w, 'workspace-external-links': 'disabled'}), 403);
    await rejects(bo.call('workspace.get-link-access', {'workspace-id': w}), 403);
    const link = await ann.call('items.share', {'item-id': board.id, role: 'viewer'});
    const v = await visit(link.url);
    const ws = await new Promise((resolve, reject) => {
      const s = new WebSocket(`${BASE.replace(/^http/, 'ws')}/api/events.sub?item-id=${board.id}`, {headers: {cookie: v.cookie}});
      s.on('message', d => JSON.parse(d).type === 'hello' && resolve(s));
      s.on('error', reject);
    });
    const closed = new Promise(resolve => ws.on('close', resolve));
    await ann.call('workspace.set-link-access', {'workspace-id': w, 'workspace-external-links': 'disabled'});
    await Promise.race([closed, new Promise((_, reject) => setTimeout(() => reject(new Error('the socket stayed open')), 5000))]);
    await rejects(v.call('items.sync-shared', {'item-id': board.id}), 403);
    await rejects(ann.call('items.share', {'item-id': board.id, role: 'viewer'}), 403, 'public-links-disabled');
    const again = await fetch(link.url.replace(/^https?:\/\/[^/]+/, BASE), {redirect: 'manual', headers: {'x-forwarded-for': ip()}});
    assert.equal(again.status, 403);
    assert.equal(again.headers.get('set-cookie'), null);
    // People and teams can still be given access.
    await ann.call('items.share', {'item-id': board.id, email: 'extra-someone@test.dev', role: 'viewer'});
    // On again, the link works as before.
    await ann.call('workspace.set-link-access', {'workspace-id': w, 'workspace-external-links': 'allowed'});
    assert.equal((await v.call('items.sync-shared', {'item-id': board.id})).role, 'viewer');
    await rejects(ann.call('workspace.set-link-access', {'workspace-id': w, 'workspace-external-links': 'maybe'}), 400);
  });
});
