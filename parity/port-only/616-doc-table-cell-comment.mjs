import {strict as assert} from 'node:assert';
import {createRequire} from 'node:module';
// A comment on a cell of a table in a doc: the bar's Add comment on the selected
// cell opens a box under the cell, posting it leaves a badge at the cell's bottom
// left that opens the thread again. The comment is attached to [row-id col-id].
// Original: common.table.comment.* and page.table.comment.state.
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
    const items = async () => plain(reader.read(await page.evaluate(() => window.__parity.document().data)));
    await page.locator('[aria-label="Create new..."]').first().click({force: true});
    await page.waitForTimeout(800);
    await page.getByText('Doc', {exact: true}).first().click();
    await page.waitForTimeout(2000);
    await page.keyboard.type('Commented table');
    await page.keyboard.press('Enter');
    await page.keyboard.type('/Table');
    await page.waitForTimeout(400);
    await page.keyboard.press('Enter');
    await settle();
    await page.keyboard.type('Head');
    await settle();
    await page.locator('[data-wc=table-block] [role=row]').nth(1).locator('[role=gridcell]').nth(0).click();
    await settle();
    // The bar of the selected body cell has the comment button.
    await page.locator('[role=menubar] button[aria-label=comment]').click();
    await settle();
    await page.keyboard.type('Cell remark');
    await settle();
    const text = (await page.locator('[data-wc=comment-editor]').first().innerText()).replace(/\s*Comment\s*Cancel\s*$/, '').trim().split('\n')[0];
    assert.equal(text, 'Cell remark', 'the text goes to the comment box, not the cell');
    await page.getByRole('button', {name: 'Comment', exact: true}).click();
    await settle();
    const comments = (await items()).filter(i => i['item-type'] === ':comment' && !i.deleted);
    assert.equal(comments.length, 1, 'the comment is saved');
    const at = comments[0].data['attached-to-id'];
    assert.ok(Array.isArray(at) && at.length === 2, 'attached to [row-id col-id]');
    const rows = (await items()).filter(i => i['item-type'] === ':tb-row');
    assert.ok(rows.some(r => r['item-id'] === at[0]), 'the first is a row of the table');
    assert.equal(await page.locator('[aria-label="Comment thread"]').count(), 1, 'a badge shows on the cell');
    // Elsewhere closes the box; the badge opens it.
    await page.mouse.click(1000, 700);
    await settle();
    assert.equal(await page.locator('[data-wc=table-block] [role=menubar]').count(), 0, 'the table is let go');
    await page.locator('[aria-label="Comment thread"]').click();
    await settle();
    assert.ok((await page.getByText('Cell remark').count()) >= 1, 'the badge opens the thread');
  }
};
