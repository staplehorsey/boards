import {strict as assert} from 'node:assert';
import {createRequire} from 'node:module';
// The slash menu's Table makes a 2x2 table in a doc: a :tb-head item under the
// doc whose :data :block is {:tag :table ...} and a :tb-row item per row. Taking
// the block out of the doc (Backspace from the paragraph after it) takes the
// items with it, and undo brings the table back.
// Original: page.table.model/insert-table and the table block of the page editor.
const transit = createRequire(import.meta.url)('transit-js');
const reader = transit.reader('json', {handlers: {DateTime: v => v, paper: v => '<path>'}});
const plain = v => {
  if (transit.isMap(v)) { const o = {}; v.forEach((val, k) => { o[transit.isKeyword(k) ? k.name() : String(k)] = plain(val); }); return o; }
  if (transit.isKeyword(v)) return ':' + v.name();
  if (transit.isUUID(v)) return String(v);
  if (Array.isArray(v)) return v.map(plain);
  if (transit.isSet(v)) return [...v].map(plain);
  return v;
};

export default {
  fixture: 'basic',
  async run({page, settle}) {
    page.on('console', m => { if (m.type() === 'error' && !m.text().includes('contentEditable')) console.log('console:', m.text().slice(0, 400)); });
    await page.locator('[aria-label="Open sidebar"]').first().click().catch(() => {});
    await page.waitForTimeout(800);
    const tableItems = async () => {
      const doc = await page.evaluate(() => window.__parity.document().data);
      return plain(reader.read(doc)).filter(i => (i['item-type'] === ':tb-head' || i['item-type'] === ':tb-row') && !i.deleted);
    };
    await page.locator('[aria-label="Create new..."]').first().click({force: true});
    await page.waitForTimeout(800);
    await page.getByText('Doc', {exact: true}).first().click();
    await page.waitForTimeout(2000);
    await page.keyboard.type('Table block');
    await page.keyboard.press('Enter');
    await page.keyboard.type('/Table');
    await page.waitForTimeout(400);
    await page.keyboard.press('Enter');
    await settle();
    await page.waitForSelector('[data-wc=table-block]');
    let items = await tableItems();
    const head = items.filter(i => i['item-type'] === ':tb-head');
    const rows = items.filter(i => i['item-type'] === ':tb-row');
    assert.equal(head.length, 1, 'one head');
    assert.equal(rows.length, 2, 'two rows');
    assert.equal(head[0].data.block.tag, ':table', 'the head says where the table sits');
    assert.equal(Object.keys(head[0].data.cols).length, 2, 'two columns');
    assert.equal(await page.locator('[data-wc=table-block] [role=row]').count(), 2, 'two rows drawn');
    assert.equal(await page.locator('[data-wc=table-block] [role=columnheader], [data-wc=table-block] [role=gridcell]').count(), 4, 'four cells drawn');
    // Taking the block out takes the items with it.
    await page.locator('[data-wc=page-viewport] p[data-block-id]').last().click({force: true});
    await page.keyboard.press('Backspace');
    await settle();
    assert.equal(await page.locator('[data-wc=table-block]').count(), 0, 'the block is gone');
    assert.equal((await tableItems()).length, 0, 'its items are deleted');
    await page.keyboard.press('ControlOrMeta+z');
    await settle();
    assert.equal(await page.locator('[data-wc=table-block]').count(), 1, 'undo brings the table back');
    assert.equal((await tableItems()).length, 3, 'with its items');
  }
};
