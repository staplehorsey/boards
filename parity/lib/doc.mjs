// Reads the persisted library of a page (window.__parity.document()) into plain
// objects, for port-only scenarios that check what a feature stored.
import transit from 'transit-js';

const reader = transit.reader('json', {
  mapBuilder: {init: () => new Map(), add: (m, k, v) => m.set(k, v), finalize: m => m},
  handlers: {DateTime: () => '<time>', paper: rep => ({'#paper': rep})},
  defaultHandler: (tag, rep) => ({['#' + tag]: rep})
});

function plain(value) {
  if (value == null || typeof value !== 'object') return value;
  if (transit.isKeyword(value)) return value.toString().replace(/^:/, '');
  if (transit.isUUID(value)) return value.toString();
  if (Array.isArray(value)) return value.map(plain);
  if (transit.isSet(value)) return [...value.values()].map(plain);
  if (transit.isMap(value) || value instanceof Map) {
    const out = {};
    value.forEach((v, k) => { out[typeof k === 'string' ? k : String(plain(k))] = plain(v); });
    return out;
  }
  if (typeof value.toString === 'function' && value.constructor?.name === 'Long') return Number(value.toString());
  return value;
}

// Every item of the library as {'item-id', 'item-type', data, …}.
export const items = async page => {
  const doc = await page.evaluate(() => window.__parity.document());
  return plain(reader.read(doc.data));
};

// The board objects of the library whose object-type is `type`.
export const objectsOfType = (all, type) =>
  all.filter(i => i['item-type'] === 'object' && i.data?.['object-type'] === type && !i.deleted);

// The text of an object's blocks, a line per block.
export const textOf = object =>
  Object.values(object.data?.content ?? {})
    .sort((a, b) => (a.idx < b.idx ? -1 : 1))
    .map(b => (b.content ?? []).map(function walk(n) { return typeof n === 'string' ? n : Array.isArray(n) ? n.slice(1).map(walk).join('') : ''; }).join(''))
    .join('\n');
