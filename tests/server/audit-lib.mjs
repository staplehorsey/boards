// Helpers for the server audit's proofs (docs/SERVER-AUDIT.md). Each proof
// asserts what the server should do; a proof that fails shows a finding that
// is still open. Unlike `run`/`step`, a failing proof doesn't stop the
// others: all run, then a summary, and the exit code is 1 if any failed.
import WebSocket from 'ws';
import {BASE, assert, transit, uuid} from './lib-api.mjs';

const results = [];

/** Runs proof `id` (the finding's id in docs/SERVER-AUDIT.md). */
export async function proof(id, title, fn) {
  const t = Date.now();
  try {
    await fn();
    results.push({id, title, ok: true});
    console.log(`  ✓ ${id} ${title} (${Date.now() - t}ms)`);
  } catch (e) {
    results.push({id, title, ok: false, why: e.message.split('\n')[0]});
    console.log(`  ✗ ${id} ${title}\n      ${e.message.split('\n').slice(0, 3).join('\n      ')}`);
  }
}

/** The summary; exits 1 when a proof failed (a finding still open). */
export function report(name) {
  const failed = results.filter(r => !r.ok);
  console.log(`${failed.length ? 'OPEN' : 'ok'} ${name}: ${results.length - failed.length} hold, ${failed.length} open${failed.length ? ` (${failed.map(r => r.id).join(', ')})` : ''}`);
  process.exit(failed.length ? 1 : 0);
}

/** A socket on `query` (workspace-id=… or item-id=…) as `headers`; `write(items)` answers `written` or `error`. */
export function socket(query, headers, base = BASE) {
  return new Promise((resolve, reject) => {
    const ws = new WebSocket(`${base.replace(/^http/, 'ws')}/api/events.sub?${query}`, {headers});
    const answers = [], waiting = [], heard = [];
    const s = {
      ws, heard,
      write: items => { ws.send(JSON.stringify({type: 'write', items})); return new Promise(r => answers.length ? r(answers.shift()) : waiting.push(r)); },
      close: () => ws.close(),
    };
    ws.on('message', d => {
      const m = JSON.parse(d);
      heard.push(m);
      if (m.type === 'hello') resolve(s);
      if (m.type === 'written' || m.type === 'error') {
        const next = waiting.shift();
        if (next) next(m); else answers.push(m);
      }
    });
    ws.on('unexpected-response', (_, res) => reject(new Error(`socket: ${res.statusCode}`)));
    ws.on('error', reject);
  });
}

/** A sticky note on `parent`. */
export const sticky = (parent, text = 'x', id = uuid()) => ({'item-id': id, 'parent-id': parent, 'item-type': 'object',
  data: transit({'object-type': ':simple-note', text}), title: ''});

/** A comment by `userId` (as the client writes one: its author is in its data). */
export const comment = (board, userId, text, id = uuid()) => ({'item-id': id, 'parent-id': board, 'item-type': 'comment', title: '',
  data: JSON.stringify(['^ ', '~:user-id', `~u${userId}`, '~:content', [[`~:p`, text]]])});

/** A folder under `parent`. */
export const folder = (parent, title = 'F', id = uuid()) => ({'item-id': id, 'parent-id': parent, 'item-type': 'folder', title,
  data: transit({title})});

/** A workspace's shared section (where boards go), as a first load lists it. */
export async function sharedSection(me, w) {
  const {items} = await me.call('items.sync', {'workspace-id': w, since: 0});
  const sections = items.filter(i => i['item-type'] === 'section' && i['parent-id'] === w);
  return (sections.find(s => !/private/i.test(s.data)) ?? sections[0])['item-id'];
}

/** A random address: a test's pretend client (x-dev-client-ip), or what a client claims in X-Forwarded-For. */
export const ip = () => `10.${Math.floor(Math.random() * 250)}.${Math.floor(Math.random() * 250)}.${Math.floor(Math.random() * 250)}`;

export {assert};
