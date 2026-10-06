// Reads the persisted document of the page as plain items (for port-only
// scenarios that need an item's id or data).
import transit from 'transit-js';

const reader = transit.reader('json', {handlers: {DateTime: v => v, paper: () => '<path>'}});

const plain = v => {
  if (transit.isMap(v)) {
    const o = {};
    v.forEach((val, k) => { o[transit.isKeyword(k) ? k.name() : String(k)] = plain(val); });
    return o;
  }
  if (transit.isKeyword(v)) return ':' + v.name();
  if (transit.isUUID(v)) return String(v);
  if (transit.isSet?.(v)) { const a = []; v.forEach(x => a.push(plain(x))); return a; }
  if (Array.isArray(v)) return v.map(plain);
  return v;
};

// All items of the document: [{item-id, item-type, parent-id, data, ...}].
export async function readItems(page) {
  const doc = await page.evaluate(() => window.__parity.document());
  return plain(reader.read(doc.data));
}

// The first item of `type` (":task", ":object" with object-type, ...) satisfying `pred`.
export async function findItem(page, type, pred = () => true) {
  return (await readItems(page)).find(i => i['item-type'] === type && pred(i));
}

// Dispatches an app event the way the app's own code does.
export const dispatch = (page, event, ...args) => page.evaluate(([e, a]) => window.__parity.dispatch(e, ...a), [event, args]);
