// Helpers for the collaboration audit (tests/server/collab-audit.mjs): drive
// the real client in several browsers through its own functions (a dev build
// keeps the namespaces global), and read what each client and the server end
// up with.
import transit from 'transit-js';
import {BASE, email, login, ready, waitFor} from './lib.mjs';

// Installed in each page: edits made the way the app makes them (the same
// state functions its commands call), so the sync path is the real one.
export const PAGE_HELPERS = () => {
  const c = cljs.core;
  const K = (s) => s.includes('/') ? c.keyword(...s.split('/')) : c.keyword(s);
  const U = (s) => c.uuid(s);
  const db = () => c.deref(uni.flow.app_db);
  const key = (k) => typeof k === 'string' && k.startsWith('#u:') ? U(k.slice(3)) : typeof k === 'number' ? k : K(k);
  const clj = (v) => {
    if (typeof v === 'string' && v.startsWith(':')) return K(v.slice(1));
    if (typeof v === 'string' && v.startsWith('#u:')) return U(v.slice(3));
    if (Array.isArray(v)) return c.vec(v.map(clj));
    if (v && typeof v === 'object' && v.__set) return c.set(v.__set.map(clj));
    if (v && typeof v === 'object') return c.into(c.PersistentArrayMap.EMPTY, Object.entries(v).map(([k, x]) => c.vector(key(k), clj(x))));
    return v;
  };
  const path = (p) => c.vec(p.map(key));
  const js = (x) => JSON.parse(JSON.stringify(c.clj__GT_js(x), (k, v) => (v && typeof v === 'object' && 'uuid' in v && '__hash' in v) ? v.uuid : v));
  const swap = (f) => { c.swap_BANG_(uni.flow.app_db, f); };
  const get = (d, id) => items.state.get_item(d, U(id));
  const vk = (d) => uni.flow.sub(d, K('board.viewport.state/focused-pane-viewport-key'));
  const upd = board.object.state.upd;
  window.__audit = {
    item: (id) => { const i = get(db(), id); return i ? js(i) : null; },
    // Sets `value` at `p` in item `id` (an object as the board saves one, any other item as the store does).
    set: (id, p, value) => swap((d) => {
      const i = get(d, id);
      const next = c.assoc_in(i, path(p), clj(value));
      return c.keyword_identical_QMARK_(c.get(i, K('item-type')), K('object')) ? upd.update_object(d, next) : items.state.upsert_item_and_sync(d, next);
    }),
    setMany: (id, pairs) => swap((d) => {
      let i = get(d, id);
      for (const [p, v] of pairs) i = c.assoc_in(i, path(p), clj(v));
      return c.keyword_identical_QMARK_(c.get(i, K('item-type')), K('object')) ? upd.update_object(d, i) : items.state.upsert_item_and_sync(d, i);
    }),
    // Sets an item-level field (parent-id, deleted…).
    setField: (id, k, value) => swap((d) => {
      const i = c.assoc(get(d, id), K(k), clj(value));
      return c.keyword_identical_QMARK_(c.get(i, K('item-type')), K('object')) ? upd.update_object(d, i) : items.state.upsert_item_and_sync(d, i);
    }),
    add: (object) => swap((d) => board.object.state.add.add_object(d, clj(object))),
    translate: (board, id, dx, dy) => swap((d) => board_move(d, board, id, dx, dy)),
    remove: (id) => swap((d) => board.object.state.del.delete_objects(d, c.vector(get(d, id)))),
    reorder: (id, dir) => swap((d) => upd.reorder_object(d, U(id), K(dir))),
    select: (ids) => swap((d) => board.selection.state.set_selected_object_ids(d, vk(d), c.vec(ids.map(U)))),
    group: () => swap((d) => board.group.state.upd.group_selected_objects(d, vk(d))),
    ungroup: (groupId) => swap((d) => board.group.state.upd.ungroup_groups(d, vk(d), c.vector(U(groupId)))),
    addChild: (parentId) => swap((d) => board.mindmap.state.add_child_node(d, vk(d), U(parentId))),
    checkpoint: () => swap((d) => board.undo.state.reg_checkpoint(d)),
    undo: () => swap((d) => board.undo.state.undo(d)),
    // The objects of the open board: those in the z-order index, by id.
    zIndexed: (boardId) => {
      const idx = c.get_in(db(), path(['items', '#u:' + boardId, 'woc', 'object-index']));
      return idx ? js(uni.core.vindex.ordered_ids(idx)) : [];
    },
    children: (boardId) => js(c.vals(c.get_in(db(), path(['items', '#u:' + boardId, 'woc', 'items'])))),
    stag: () => null,
  };
  function board_move(d, b, id, dx, dy) {
    return board.object.state.move.translate_objects(d, U(b), c.hash_map(U(id), clj({x: dx, y: dy})));
  }
};

// Plain JS of a server item's transit data (keywords as names, sets as arrays).
const reader = transit.reader('json');
export function plain(v) {
  if (v == null) return v;
  if (transit.isKeyword(v)) return v.name();
  if (transit.isUUID(v)) return v.toString();
  if (transit.isMap(v) || v instanceof Map || (v && v.forEach && v.keys && typeof v.get === 'function' && !Array.isArray(v))) {
    const o = {};
    v.forEach((val, k) => { o[transit.isKeyword(k) ? k.name() : String(k)] = plain(val); });
    return o;
  }
  if (transit.isSet(v)) { const a = []; v.forEach(x => a.push(plain(x))); return a; }
  if (Array.isArray(v)) return v.map(plain);
  if (transit.isTaggedValue && transit.isTaggedValue(v)) return String(v.rep);
  return v;
}
export const decode = text => plain(reader.read(text));

// A service call as `who` (the dev header).
export async function call(who, action, params = {}) {
  const res = await fetch(`${BASE}/api/${action}`, {method: 'POST',
    headers: {'x-dev-user': email(who), 'content-type': 'application/json'}, body: JSON.stringify({params})});
  const text = await res.text();
  if (!res.ok) throw new Error(`${action}: ${res.status} ${text.slice(0, 300)}`);
  return JSON.parse(text);
}

// The server's version of items, decoded: {id: {item fields, data}}.
export async function serverItems(who, workspaceId, ids) {
  const all = (await call(who, 'items.sync', {'workspace-id': workspaceId, since: 1})).items;
  const out = {};
  for (const i of all) if (!ids || ids.includes(i['item-id'])) out[i['item-id']] = {...i, data: i.data ? decode(i.data) : null};
  return out;
}

export async function openBoard(p, boardId) {
  await p.page.goto(`${BASE}/?item=${boardId}`);
  await ready(p.page);
  await waitFor(async () => (await p.page.evaluate(() => window.__boards.selectedId())) === boardId, {message: `${p.name} on the board`, timeout: 15000});
  await p.page.evaluate(`(${PAGE_HELPERS.toString()})()`);
}

export async function waitItems(p, ids) {
  await waitFor(async () => (await p.page.evaluate(ids => ids.every(id => window.__audit.item(id)), ids)), {message: `${p.name} has the items`, timeout: 15000});
}

export {email, login, waitFor};
