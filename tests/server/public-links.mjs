// Public access: an item's own address opens for someone without an account
// when its public access is on (`:public {:access :password
// :allow-visitor-updates}`, server/src/visitors.rs and sharing.rs), as an
// anonymous visitor. What it grants, and nothing else: a visitor views unless
// visitor updates are allowed (then comments, or edits), never reaches the
// workspace, other items, invitations, MCP, reports or the rest of the API; a
// password, turning it off and a changed setting apply at once, also to an
// open socket. The Embed… code's /embed/ route and the frame headers.
//
//   BOARDS_URL=http://localhost:8850 node tests/server/public-links.mjs
import WebSocket from 'ws';
import {BASE, assert, boardWrite, join, rejects, run, step, user} from './lib-api.mjs';

const enc = v => typeof v === 'string' && v.startsWith(':') ? `~${v}` : Array.isArray(v) ? v.map(enc)
  : v && typeof v === 'object' ? ['^ ', ...Object.entries(v).flatMap(([k, x]) => [`~:${k}`, enc(x)])] : v;
const transit = v => JSON.stringify(enc(v));
// A fresh address per run, so the visitor limit per address doesn't carry over between runs.
const ip = () => `10.${Math.floor(Math.random() * 250)}.${Math.floor(Math.random() * 250)}.${Math.floor(Math.random() * 250)}`;
// The short id a board's labeled URL ends with: base58 of the uuid's 16 bytes.
const ALPHABET = '123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz';
function shortId(id) {
  let n = BigInt(`0x${id.replace(/-/g, '')}`), s = '';
  while (n > 0n) { s = ALPHABET[Number(n % 58n)] + s; n /= 58n; }
  return s;
}

// A caller with cookie `jar` (a visitor's session).
function caller(jar) {
  return {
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
}

// Someone without an account opens item `id` (a uuid or a labeled URL's
// slug), as the app does: account.get-visitor-token. Answers the response,
// its body and a caller with the visitor's cookie.
async function visit(id, {address = ip()} = {}) {
  const res = await fetch(`${BASE}/api/account.get-visitor-token`, {method: 'POST',
    headers: {'content-type': 'application/json', 'x-forwarded-for': address}, body: JSON.stringify({params: {'item-id': id}})});
  const set = res.headers.get('set-cookie');
  const body = await res.json().catch(() => null);
  return {res, body, setCookie: set, caller: caller(set?.split(';')[0])};
}

// Opens `url` (the /embed/ route) without an account.
async function open(url, {address = ip()} = {}) {
  const res = await fetch(url, {redirect: 'manual', headers: {'x-forwarded-for': address}});
  const set = res.headers.get('set-cookie');
  return {res, location: res.headers.get('location'), setCookie: set, caller: caller(set?.split(';')[0])};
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
const comment = (parent, me, text) => ({'item-id': crypto.randomUUID(), 'parent-id': parent, 'item-type': 'comment',
  data: {content: [[':p', text]], 'user-id': me}});

await run('public access', async () => {
  const ann = user('PubAnn'), mia = user('PubMia');
  const w = await ann.workspace();
  await join(ann, w, mia, 'viewer');
  const board = boardWrite({title: 'Public board'}), other = boardWrite({title: 'Private board'});
  await ann.write(w, [board.item, other.item]);
  const setPublic = (params = {}, id = board.id) => ann.call('items.set-public-access', {'item-id': id, ...params});

  await step('an item without public access makes no visitor', async () => {
    for (const id of [board.id, other.id, crypto.randomUUID(), 'not-an-id']) {
      const {res, setCookie} = await visit(id);
      assert.ok(res.status === 404 || res.status === 400, `${id}: ${res.status}`);
      assert.equal(setCookie, null);
    }
    assert.equal((await ann.call('items.get-public-access', {'item-id': board.id})).access, 'disabled');
  });

  let viewer;
  await step('with public access on, a visitor opens the board\'s own address without an account, as a viewer', async () => {
    const set = await setPublic({access: 'view'});
    assert.deepEqual(set, {access: 'view', 'password?': false, 'allow-visitor-updates': false});
    // The labeled URL's slug works as well as the uuid.
    const bySlug = await visit(`Public-board-${shortId(board.id)}`);
    assert.equal(bySlug.res.status, 200);
    assert.equal(bySlug.body['item-id'], board.id);
    const v = await visit(board.id);
    assert.equal(v.res.status, 200);
    assert.match(v.setCookie, /^boards_visitor=[0-9a-f]{64}; Path=\/; HttpOnly; Max-Age=2592000; SameSite=Lax$/);
    viewer = v.caller;
    const me = await viewer.call('account.get-user');
    assert.equal(me['visitor?'], true);
    assert.deepEqual(me.workspaces, []);
    assert.equal((await viewer.call('items.open-public', {'item-id': board.id}))['member?'], false);
    const shared = await viewer.call('items.sync-shared', {'item-id': board.id});
    assert.equal(shared.role, 'viewer');
    assert.ok(shared.items.some(i => i['item-id'] === board.id));
    assert.equal((await ann.call('account.get-avatar', {'user-id': me['user-id']})).name, 'Anonymous viewer');
    // Signed in, the token call only says so.
    const signedIn = await ann.call('account.get-visitor-token', {'item-id': board.id});
    assert.equal(signedIn['visitor?'], false);
  });

  await step('a visitor reaches nothing else: other items, the workspace, the API, invitations, MCP, reports', async () => {
    await rejects(viewer.call('items.sync-shared', {'item-id': other.id}), 403);
    await rejects(viewer.call('items.open-public', {'item-id': other.id}), 404);
    for (const [action, params] of [
      ['workspace.create', {name: 'Mine'}], ['workspace.list-members', {'workspace-id': w}],
      ['items.sync', {'workspace-id': w, since: 0}], ['items.share', {'item-id': board.id, email: 'x@test.dev', role: 'viewer'}],
      ['items.list-shares', {'item-id': board.id}], ['items.request-access', {'item-id': other.id}],
      ['items.get-public-access', {'item-id': board.id}], ['items.set-public-access', {'item-id': board.id, access: 'readwrite'}],
      ['notifications.list', {'workspace-id': w}], ['account.create-api-token', {name: 'x', 'workspace-id': w}],
      ['assets.presign', {'workspace-id': w, 'content-type': 'image/png'}], ['link.enrich', {url: 'https://example.com'}],
      ['account.update-profile', {name: 'Mallory'}],
      // Only real accounts report: no abuse or bug reports from visitors.
      ['items.report-abuse', {'parent-id': board.id, description: 'spam'}],
      ['account.presign-bug-report', {description: 'x'}], ['account.notify-bug-report', {}]]) {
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
    const reply = await writeOn(ws, [comment(board.id, me, 'Hi')]);
    assert.equal(reply.type, 'error');
    ws.close();
  });

  await step('comment access: visitors only view until visitor updates are allowed, then comment, never edit', async () => {
    await setPublic({access: 'comment'});
    const {caller: v} = await visit(board.id);
    assert.equal((await v.call('items.sync-shared', {'item-id': board.id})).role, 'viewer');
    // Only an editor of the board changes it.
    await rejects(mia.call('items.set-public-access', {'item-id': board.id, 'allow-visitor-updates': true}), 403);
    await setPublic({'allow-visitor-updates': true});
    const pub = await ann.call('items.get-public-access', {'item-id': board.id});
    assert.equal(pub.access, 'comment');
    assert.equal(pub['allow-visitor-updates'], true);
    assert.equal((await v.call('items.sync-shared', {'item-id': board.id})).role, 'commenter');
    const ws = await v.socket(board.id);
    const me = (await v.call('account.get-user'))['user-id'];
    const written = await writeOn(ws, [comment(board.id, me, 'Nice board')]);
    assert.equal(written.type, 'written', JSON.stringify(written));
    const edit = await writeOn(ws, [{'item-id': board.id, 'item-type': 'file', title: 'Defaced',
      data: {'file-type': ':board', title: 'Defaced'}}]);
    assert.equal(edit.type, 'error');
    // Turned off again: the open socket hears it and may not comment any more.
    await setPublic({'allow-visitor-updates': false});
    await new Promise(r => setTimeout(r, 300));
    const again = await writeOn(ws, [comment(board.id, me, 'Still here?')]);
    assert.equal(again.type, 'error');
    ws.close();
  });

  await step('a signed-in person opens it by its public access and comments; it is then shared with them', async () => {
    const bo = user('PubBo');
    await bo.workspace();
    const opened = await bo.call('items.open-public', {'item-id': board.id});
    assert.equal(opened['member?'], false);
    assert.equal((await bo.call('items.sync-shared', {'item-id': board.id})).role, 'commenter');
    assert.ok((await bo.call('items.list-shared-with-me')).some(i => i['item-id'] === board.id));
    // A member opens it as their own workspace's.
    assert.equal((await mia.call('items.open-public', {'item-id': board.id}))['member?'], true);
    // Neither a viewer of the workspace nor someone it is public to changes it.
    await rejects(bo.call('items.set-public-access', {'item-id': board.id, access: 'readwrite'}), 403);
    await rejects(mia.call('items.set-public-access', {'item-id': board.id, access: 'disabled'}), 403);
    await rejects(setPublic({access: 'everything'}), 400);
    await rejects(setPublic({password: 'short'}), 400);
  });

  await step('a password: visitors enter it, then get in; a wrong one is refused; a new one asks again', async () => {
    await setPublic({access: 'view', password: 'correct horse'});
    const pub = await ann.call('items.get-public-access', {'item-id': board.id});
    assert.equal(pub['password?'], true);
    assert.ok(!JSON.stringify(pub).includes('correct horse') && !('password-hash' in pub), 'the password never comes back');
    const v = await visit(board.id);
    assert.equal(v.res.status, 200, 'a password-protected item still makes a visitor, who is asked for it');
    await rejects(v.caller.call('items.sync-shared', {'item-id': board.id}), 423, 'password-required');
    await rejects(v.caller.call('items.open-public', {'item-id': board.id}), 423, 'password-required');
    await rejects(v.caller.call('items.open-public', {'item-id': board.id, password: 'wrong'}), 423, 'wrong-password');
    assert.equal((await v.caller.call('items.open-public', {'item-id': board.id, password: 'correct horse'}))['item-id'], board.id);
    assert.equal((await v.caller.call('items.sync-shared', {'item-id': board.id})).role, 'viewer');
    // A member never needs it.
    assert.equal((await mia.call('items.sync-shared', {'item-id': board.id})).role, 'viewer');
    // A new password: who entered the old one enters it again.
    await setPublic({password: 'battery staple'});
    await rejects(v.caller.call('items.sync-shared', {'item-id': board.id}), 423, 'password-required');
    await v.caller.call('items.open-public', {'item-id': board.id, password: 'battery staple'});
    assert.equal((await v.caller.call('items.sync-shared', {'item-id': board.id})).role, 'viewer');
  });

  await step('password tries are limited', async () => {
    const {caller: v} = await visit(board.id);
    let last;
    for (let i = 0; i < 11; i++) {
      last = await v.call('items.open-public', {'item-id': board.id, password: `wrong ${i}`}).catch(e => e);
    }
    assert.equal(last.status, 429);
    // Even the right one, until the window passes.
    await rejects(v.call('items.open-public', {'item-id': board.id, password: 'battery staple'}), 429);
    await setPublic({password: null});
  });

  await step('turning it off shuts visitors out, also their open socket; another item\'s change doesn\'t', async () => {
    await setPublic({access: 'view'});
    const {caller: v} = await visit(board.id);
    const ws = await v.socket(board.id);
    await setPublic({access: 'view'}, other.id);
    await setPublic({access: 'disabled'}, other.id);
    await new Promise(r => setTimeout(r, 300));
    assert.equal(ws.readyState, WebSocket.OPEN);
    await setPublic({access: 'disabled'});
    await closed(ws);
    await rejects(v.call('items.sync-shared', {'item-id': board.id}), 403);
    await rejects(v.socket(board.id), 403);
    assert.equal((await visit(board.id)).res.status, 404);
  });

  await step('a folder\'s public access is its items\'; the item\'s own decides first', async () => {
    const folder = crypto.randomUUID(), inside = boardWrite({title: 'Inside', parent: folder});
    await ann.write(w, [{'item-id': folder, 'item-type': 'folder', title: 'Open folder', data: transit({title: 'Open folder'})}, inside.item]);
    await setPublic({access: 'view'}, folder);
    const v = await visit(inside.id);
    assert.equal(v.res.status, 200);
    assert.equal((await v.caller.call('items.sync-shared', {'item-id': inside.id})).role, 'viewer');
    assert.equal((await ann.call('items.get-public-access', {'item-id': inside.id}))['inherited-from'], folder);
    await setPublic({access: 'disabled'}, inside.id);
    await rejects(v.caller.call('items.sync-shared', {'item-id': inside.id}), 403);
  });

  await step('the workspace turning public link access off closes it, and it can\'t be turned on', async () => {
    await setPublic({access: 'view'});
    const {caller: v} = await visit(board.id);
    await ann.call('workspace.set-link-access', {'workspace-id': w, 'workspace-external-links': 'disabled'});
    try {
      await rejects(v.call('items.sync-shared', {'item-id': board.id}), 403);
      assert.equal((await visit(board.id)).res.status, 404);
      await rejects(setPublic({access: 'view'}), 403, 'public-links-disabled');
      assert.equal((await open(`${BASE}/embed/${shortId(board.id)}`)).res.status, 404);
    } finally {
      await ann.call('workspace.set-link-access', {'workspace-id': w, 'workspace-external-links': 'allowed'});
    }
    assert.equal((await v.call('items.sync-shared', {'item-id': board.id})).role, 'viewer');
  });

  await step('the embed route opens the app in embed mode, which other sites may frame', async () => {
    const v = await open(`${BASE}/embed/${shortId(board.id)}?color-mode=dark&presentation=1&evil=x`);
    assert.equal(v.location, `/?item=${board.id}&embed=1&color-mode=dark&presentation=1`);
    assert.ok(v.setCookie);
    assert.equal((await v.caller.call('items.sync-shared', {'item-id': board.id})).role, 'viewer');
    const closedOne = await open(`${BASE}/embed/${shortId(other.id)}`);
    assert.equal(closedOne.res.status, 404);
    assert.equal(closedOne.setCookie, null);
    const page = await fetch(`${BASE}/?item=${board.id}&embed=1`);
    assert.equal(page.headers.get('content-security-policy'), 'frame-ancestors *');
    const app = await fetch(`${BASE}/`);
    assert.equal(app.headers.get('content-security-policy'), "frame-ancestors 'self'");
  });

  await step('the old secret links are gone', async () => {
    const old = await fetch(`${BASE}/share/${'0'.repeat(64)}`, {redirect: 'manual'});
    assert.ok(old.status === 404 || (old.status === 200 && !old.headers.get('set-cookie')), `/share/: ${old.status}`);
    await rejects(ann.call('items.share', {'item-id': board.id, role: 'viewer'}), 400);
    await rejects(ann.call('items.open-share-link', {token: 'x'}), 501, 'unknown-action');
  });

  await step('visitors are limited per address', async () => {
    const address = ip();
    let last;
    for (let i = 0; i < 31; i++) last = await visit(board.id, {address});
    assert.equal(last.res.status, 429);
  });
});
