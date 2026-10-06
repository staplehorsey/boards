// Helpers for the server tests that need no browser: service calls as a
// development user (`x-dev-user`, so the server runs with DEV_AUTH=1), at
// BOARDS_URL (default http://localhost:8099).
import assert from 'node:assert/strict';

export const BASE = process.env.BOARDS_URL || 'http://localhost:8099';
export const RUN = Date.now().toString(36);
export {assert};

export const email = name => `${name.toLowerCase()}-${RUN}@test.dev`;

// A caller acting as `name`: `call(action, params)` answers the JSON body and
// throws `Error("<action>: <status> <body>")` on a failure, with `.status`
// and `.body`; `get(path)` is a GET answering the response.
export function user(name) {
  const headers = {'x-dev-user': email(name)};
  const me = {
    name,
    email: email(name),
    async call(action, params = {}) {
      const res = await fetch(`${BASE}/api/${action}`, {
        method: 'POST', headers: {...headers, 'content-type': 'application/json'}, body: JSON.stringify({params})});
      const text = await res.text();
      let body; try { body = JSON.parse(text); } catch { body = text; }
      if (!res.ok) {
        const e = new Error(`${action}: ${res.status} ${text}`);
        e.status = res.status; e.body = body;
        throw e;
      }
      return body;
    },
    get(path) { return fetch(`${BASE}${path}`, {headers, redirect: 'manual'}); },
    async put(url, bytes, type) {
      const res = await fetch(url.replace(/^https?:\/\/[^/]+/, BASE), {method: 'PUT', headers: {...headers, 'content-type': type}, body: bytes});
      if (!res.ok) throw new Error(`PUT ${url}: ${res.status}`);
    },
    // Makes a workspace owned by this user.
    async workspace(title = `${name}'s workspace`) {
      const {'workspace-id': id} = await me.call('workspace.create', {name: title});
      return id;
    },
    // Writes `items` (as the client does) into a workspace.
    async write(workspaceId, items) {
      return me.call('items.sync', {'workspace-id': workspaceId, items});
    },
  };
  return me;
}

// Adds `member` to the workspace `w` of `owner` with `role`, through an invitation.
export async function join(owner, w, member, role = 'member') {
  const {'invite-url': url} = await owner.call('workspace.invite', {'workspace-id': w, email: member.email, role});
  await member.call('workspace.accept-invitation', {token: url.split('/').pop()});
}

// Transit text of a map of keyword keys to JSON-ish values (strings starting
// with ":" are keywords), the way the client writes item data.
export function transit(map) {
  const enc = v => typeof v === 'string' && v.startsWith(':') ? `~${v}` : Array.isArray(v) ? v.map(enc)
    : v && typeof v === 'object' && Array.isArray(v['#set']) ? ['~#set', v['#set'].map(enc)]
    : v && typeof v === 'object' ? ['^ ', ...Object.entries(v).flatMap(([k, x]) => [`~:${k}`, enc(x)])] : v;
  return JSON.stringify(enc(map));
}

export const uuid = () => crypto.randomUUID();

// A board item write, with a task container, and the pieces for a card.
export function boardWrite({id = uuid(), parent, title = 'Board', container = uuid()} = {}) {
  return {id, container, item: {'item-id': id, 'parent-id': parent, 'item-type': 'file', title,
    data: transit({'file-type': ':board', title, 'task-container-id': container})}};
}

export async function uploadPng(me, workspaceId, bytes = tinyPng, itemId) {
  const {'asset-id': id, 'upload-url': url} = await me.call('assets.presign', {'workspace-id': workspaceId, 'content-type': 'image/png', ...(itemId ? {'item-id': itemId} : {})});
  await me.put(url, bytes, 'image/png');
  return id;
}

// A 1x1 PNG.
export const tinyPng = Buffer.from(
  'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==', 'base64');

export async function run(name, steps) {
  const started = Date.now();
  try {
    await steps();
    console.log(`ok ${name} (${((Date.now() - started) / 1000).toFixed(1)}s)`);
  } catch (e) {
    console.error(`FAILED ${name}:`, e);
    process.exitCode = 1;
  }
}

export async function step(label, fn) {
  const started = Date.now();
  await fn();
  console.log(`  ✓ ${label} (${Date.now() - started}ms)`);
}

export async function rejects(promise, status, code) {
  try { await promise; } catch (e) {
    assert.equal(e.status, status, e.message);
    if (code) assert.equal(e.body.error, code, e.message);
    return e;
  }
  assert.fail(`expected a ${status}`);
}
