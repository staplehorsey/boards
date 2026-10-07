// Public links: someone without an account opens a share link as an
// anonymous visitor (server/src/visitors.rs). What the link grants, and
// nothing else: a visitor views unless the link allows anonymous comments
// (and edits), never reaches the workspace, other items, invitations, MCP or
// the rest of the API; a password, a removed link and a changed setting apply
// at once, also to an open socket. The Embed… code's /embed/ route and the
// frame headers.
//
//   BOARDS_URL=http://localhost:8850 node tests/server/public-links.mjs
import WebSocket from 'ws';
import {BASE, assert, boardWrite, join, rejects, run, step, user} from './lib-api.mjs';

const enc = v => typeof v === 'string' && v.startsWith(':') ? `~${v}` : Array.isArray(v) ? v.map(enc)
  : v && typeof v === 'object' ? ['^ ', ...Object.entries(v).flatMap(([k, x]) => [`~:${k}`, enc(x)])] : v;
const transit = v => JSON.stringify(enc(v));
// A fresh address per run, so the visitor limit per address doesn't carry over between runs.
const ip = () => `10.${Math.floor(Math.random() * 250)}.${Math.floor(Math.random() * 250)}.${Math.floor(Math.random() * 250)}`;

// Opens `url` without an account: answers the redirect and a caller with the visitor's cookie.
async function visit(url, {address = ip(), cookie} = {}) {
  const res = await fetch(url.replace(/^https?:\/\/[^/]+/, BASE), {redirect: 'manual',
    headers: {'x-forwarded-for': address, ...(cookie ? {cookie} : {})}});
  const set = res.headers.get('set-cookie');
  const jar = cookie || set?.split(';')[0];
  const caller = {
    cookie: jar,
    async call(action, params = {}) {
      const r = await fetch(`${BASE}/api/${action}`, {method: 'POST', body: JSON.stringify({params}),
        headers: {'content-type': 'application/json', ...(jar ? {cookie: jar} : {})}});
      const text = await r.text();
      let body; try { body = JSON.parse(text); } catch { body = text; }
      if (!r.ok) { const e = new Error(`${action}: ${r.status} ${text}`); e.status = r.status; e.body = body; throw e; }
      return body;
    },
    // The live socket of a shared item, as a guest: resolves once it says hello.
    socket(itemId) {
      return new Promise((resolve, reject) => {
        const ws = new WebSocket(`${BASE.replace(/^http/, 'ws')}/api/events.sub?item-id=${itemId}`, {headers: {cookie: jar}});
        ws.replies = [];
        ws.on('message', d => { const m = JSON.parse(d); ws.replies.push(m); if (m.type === 'hello') resolve(ws); });
        ws.on('unexpected-response', (req, r) => {
          req.destroy();
          reject(Object.assign(new Error(`socket: ${r.statusCode}`), {status: r.statusCode}));
        });
        ws.on('error', reject);
      });
    },
  };
  return {res, location: res.headers.get('location'), setCookie: set, caller};
}

// Writes `items` on socket `ws`; answers the server's reply (written or error).
function writeOn(ws, items) {
  return new Promise(resolve => {
    const n = ws.replies.length;
    ws.send(JSON.stringify({type: 'write', items: items.map(i => ({deleted: false, title: '', ...i, data: transit(i.data)}))}));
    const started = Date.now();
    const t = setInterval(() => {
      const m = ws.replies.slice(n).find(r => r.type === 'written' || r.type === 'error');
      const late = Date.now() - started > 5000 && {type: 'timeout', closed: ws.readyState !== WebSocket.OPEN};
      if (m || late) { clearInterval(t); resolve(m || late); }
    }, 20);
  });
}
const closed = ws => new Promise((resolve, reject) => {
  if (ws.readyState === WebSocket.CLOSED) return resolve();
  ws.on('close', resolve);
  setTimeout(() => reject(new Error('the socket stayed open')), 5000);
});

await run('public links', async () => {
  const ann = user('PubAnn'), mia = user('PubMia');
  const w = await ann.workspace();
  await join(ann, w, mia, 'viewer');
  const board = boardWrite({title: 'Public board'}), other = boardWrite({title: 'Private board'});
  await ann.write(w, [board.item, other.item]);
  const share = (params = {}) => ann.call('items.share', {'item-id': board.id, ...params});

  await step('an unknown link makes no visitor', async () => {
    const {res, setCookie} = await visit(`${BASE}/share/${'0'.repeat(64)}`);
    assert.equal(res.status, 404);
    assert.equal(setCookie, null);
  });

  let viewer;
  await step('a visitor opens a link without an account and sees what it shares, as a viewer', async () => {
    const link = await share({role: 'viewer'});
    const v = await visit(link.url);
    assert.equal(v.res.status, 302);
    assert.equal(v.location, `/?item=${board.id}`);
    assert.match(v.setCookie, /^boards_visitor=[0-9a-f]{64}; Path=\/; HttpOnly; Max-Age=2592000; SameSite=Lax$/);
    viewer = v.caller;
    const me = await viewer.call('account.get-user');
    assert.equal(me['visitor?'], true);
    assert.deepEqual(me.workspaces, []);
    const shared = await viewer.call('items.sync-shared', {'item-id': board.id});
    assert.equal(shared.role, 'viewer');
    assert.ok(shared.items.some(i => i['item-id'] === board.id));
    assert.equal((await ann.call('account.get-avatar', {'user-id': me['user-id']})).name, 'Anonymous viewer');
  });

  await step('a visitor reaches nothing else: other items, the workspace, the API, invitations, MCP', async () => {
    await rejects(viewer.call('items.sync-shared', {'item-id': other.id}), 403);
    for (const [action, params] of [
      ['workspace.create', {name: 'Mine'}], ['workspace.list-members', {'workspace-id': w}],
      ['items.sync', {'workspace-id': w, since: 0}], ['items.share', {'item-id': board.id}],
      ['items.list-shares', {'item-id': board.id}], ['items.request-access', {'item-id': other.id}],
      ['notifications.list', {'workspace-id': w}], ['account.create-api-token', {name: 'x', 'workspace-id': w}],
      ['assets.presign', {'workspace-id': w, 'content-type': 'image/png'}], ['link.enrich', {url: 'https://example.com'}],
      ['account.update-profile', {name: 'Mallory'}]]) {
      await rejects(viewer.call(action, params), 403, 'sign-in-required');
    }
    const {'invite-url': invite} = await ann.call('workspace.invite', {'workspace-id': w, email: 'pub-visitor@test.dev'});
    await rejects(viewer.call('workspace.accept-invitation', {token: invite.split('/').pop()}), 403);
    const res = await fetch(invite.replace(/^https?:\/\/[^/]+/, BASE), {redirect: 'manual', headers: {cookie: viewer.cookie}});
    assert.match(res.headers.get('location'), /^\/auth\/login/, 'an invitation asks a visitor to sign in');
    assert.ok(!(await ann.call('workspace.list-members', {'workspace-id': w})).some(m => m.email === ''), 'no visitor joined');
    const mcp = await fetch(`${BASE}/mcp`, {method: 'POST', headers: {'content-type': 'application/json', cookie: viewer.cookie},
      body: JSON.stringify({jsonrpc: '2.0', id: 1, method: 'tools/list'})});
    assert.equal(mcp.status, 403);
    await rejects(viewer.socket(other.id), 403);
  });

  await step('a visitor\'s session reaches no other route either: uploads, exports, history, admin, app tokens', async () => {
    const h = {cookie: viewer.cookie, 'content-type': 'application/json'};
    for (const [action, params] of [
      ['attachment.initiate-upload', {'workspace-id': w, 'item-id': board.id, 'content-type': 'image/png', 'file-name': 'x.png', size: 10}],
      ['items.list-log', {'item-id': board.id}], ['workspace.create', {name: 'Mine'}]]) {
      await rejects(viewer.call(action, params), 403, 'sign-in-required');
    }
    const exp = await fetch(`${BASE}/api/workspace.export?item-id=${board.id}`, {method: 'POST', headers: h, body: JSON.stringify({params: {'item-id': board.id}})});
    assert.equal(exp.status, 403, 'export');
    const imp = await fetch(`${BASE}/api/workspace.import?workspace-id=${w}`, {method: 'POST', headers: {cookie: viewer.cookie}, body: 'x'});
    assert.equal(imp.status, 403, 'import');
    const csv = await fetch(`${BASE}/api/task-export.fetch?workspace-id=${w}&project-id=${board.id}`, {headers: {cookie: viewer.cookie}});
    assert.equal(csv.status, 403, 'task export');
    const ws = await fetch(`${BASE}/api/events.sub?workspace-id=${w}`, {headers: {cookie: viewer.cookie}});
    assert.ok(ws.status >= 400, 'the workspace socket');
    const admin = await fetch(`${BASE}/admin`, {headers: {cookie: viewer.cookie}, redirect: 'manual'});
    assert.ok(admin.status === 403 || admin.status === 302, `admin: ${admin.status}`);
    // /auth/connect hands out API tokens: a visitor is sent to sign in, and the form is refused.
    const connect = await fetch(`${BASE}/auth/connect?origin=${encodeURIComponent('https://app.example')}&state=s1`, {headers: {cookie: viewer.cookie}, redirect: 'manual'});
    assert.match(connect.headers.get('location') || '', /^\/auth\/login/);
    const allow = await fetch(`${BASE}/auth/connect`, {method: 'POST', redirect: 'manual', headers: {cookie: viewer.cookie, 'content-type': 'application/x-www-form-urlencoded'},
      body: new URLSearchParams({origin: 'https://app.example', state: 's1', allow: '1'})});
    assert.equal(allow.status, 403, 'connect allow');
  });

  await step('a viewer visitor can\'t write, even a comment, on the live socket', async () => {
    const ws = await viewer.socket(board.id);
    const me = (await viewer.call('account.get-user'))['user-id'];
    const reply = await writeOn(ws, [{'item-id': crypto.randomUUID(), 'parent-id': board.id, 'item-type': 'comment',
      data: {content: [[':p', 'Hi']], 'user-id': me}}]);
    assert.equal(reply.type, 'error');
    ws.close();
  });

  await step('a commenting link: visitors only view until anonymous comments are allowed, then they comment, never edit', async () => {
    const link = await share({role: 'commenter'});
    const {caller: v} = await visit(link.url);
    assert.equal((await v.call('items.sync-shared', {'item-id': board.id})).role, 'viewer');
    // Only an editor of the board changes the setting; it is for links only.
    await rejects(mia.call('items.set-share-anonymous', {'share-id': link['share-id'], allow: true}), 403);
    await ann.call('items.set-share-anonymous', {'share-id': link['share-id'], allow: true});
    const shares = await ann.call('items.list-shares', {'item-id': board.id});
    assert.equal(shares.find(s => s['share-id'] === link['share-id'])['allow-anonymous?'], true);
    assert.equal((await v.call('items.sync-shared', {'item-id': board.id})).role, 'commenter');
    const ws = await v.socket(board.id);
    const me = (await v.call('account.get-user'))['user-id'];
    const comment = await writeOn(ws, [{'item-id': crypto.randomUUID(), 'parent-id': board.id, 'item-type': 'comment',
      data: {content: [[':p', 'Nice board']], 'user-id': me}}]);
    assert.equal(comment.type, 'written', JSON.stringify(comment));
    const edit = await writeOn(ws, [{'item-id': board.id, 'item-type': 'file', title: 'Defaced',
      data: {'file-type': ':board', title: 'Defaced'}}]);
    assert.equal(edit.type, 'error');
    // Turned off again: the open socket hears it and may not comment any more.
    await ann.call('items.set-share-anonymous', {'share-id': link['share-id'], allow: false});
    await new Promise(r => setTimeout(r, 300));
    const again = await writeOn(ws, [{'item-id': crypto.randomUUID(), 'parent-id': board.id, 'item-type': 'comment',
      data: {content: [[':p', 'Still here?']], 'user-id': me}}]);
    assert.equal(again.type, 'error');
    ws.close();
    // A signed-in person with the same link comments without it.
    const bo = user('PubBo');
    await bo.call('items.open-share-link', {token: link.token});
    assert.equal((await bo.call('items.sync-shared', {'item-id': board.id})).role, 'commenter');
  });

  await step('the setting is for links only, and a link\'s address is for the board\'s editors', async () => {
    const person = await share({email: 'pub-someone@test.dev', role: 'viewer'});
    await rejects(ann.call('items.set-share-anonymous', {'share-id': person['share-id'], allow: true}), 400);
    const asEditor = await ann.call('items.list-shares', {'item-id': board.id});
    assert.ok(asEditor.filter(s => s.kind === 'link').every(s => s.url && s.token));
    const asViewer = await mia.call('items.list-shares', {'item-id': board.id});
    assert.ok(asViewer.filter(s => s.kind === 'link').every(s => s.url === null && s.token === null));
  });

  await step('a password: visitors enter it, then get in; a wrong one is refused', async () => {
    const link = await share({role: 'viewer', password: 'correct horse'});
    const v = await visit(link.url);
    assert.equal(v.location, `/?share=${link.token}`);
    await rejects(v.caller.call('items.sync-shared', {'item-id': board.id}), 403);
    await rejects(v.caller.call('items.open-share-link', {token: link.token}), 423, 'password-required');
    await rejects(v.caller.call('items.open-share-link', {token: link.token, password: 'wrong'}), 423, 'wrong-password');
    assert.equal((await v.caller.call('items.open-share-link', {token: link.token, password: 'correct horse'}))['item-id'], board.id);
    assert.equal((await v.caller.call('items.sync-shared', {'item-id': board.id})).role, 'viewer');
  });

  await step('removing the link shuts visitors out, also their open socket', async () => {
    const link = await share({role: 'viewer'});
    const {caller: v} = await visit(link.url);
    const ws = await v.socket(board.id);
    // A change to another board's shares doesn't concern this socket.
    const elsewhere = await ann.call('items.share', {'item-id': other.id, role: 'viewer'});
    await ann.call('items.unshare', {'share-id': elsewhere['share-id']});
    await new Promise(r => setTimeout(r, 300));
    assert.equal(ws.readyState, WebSocket.OPEN);
    // Only this link lets this visitor in.
    await ann.call('items.unshare', {'share-id': link['share-id']});
    await closed(ws);
    await rejects(v.call('items.sync-shared', {'item-id': board.id}), 403);
    await rejects(v.socket(board.id), 403);
  });

  await step('the embed route opens the app in embed mode, which other sites may frame', async () => {
    const link = await share({role: 'viewer'});
    const v = await visit(`${link.url.replace('/share/', '/embed/')}?color-mode=dark&presentation=1&evil=x`);
    assert.equal(v.location, `/?item=${board.id}&embed=1&color-mode=dark&presentation=1`);
    assert.ok(v.setCookie);
    const page = await fetch(`${BASE}/?item=${board.id}&embed=1`);
    assert.equal(page.headers.get('content-security-policy'), 'frame-ancestors *');
    const app = await fetch(`${BASE}/`);
    assert.equal(app.headers.get('content-security-policy'), "frame-ancestors 'self'");
  });

  await step('visitors are limited per address', async () => {
    const link = await share({role: 'viewer'});
    const address = ip();
    let last;
    for (let i = 0; i < 31; i++) last = await visit(link.url, {address});
    assert.equal(last.res.status, 429);
  });
});
