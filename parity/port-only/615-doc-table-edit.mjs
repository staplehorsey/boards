import {strict as assert} from 'node:assert';
import {createRequire} from 'node:module';
// A table in a doc is edited with the table engine of the boards: the first cell
// takes the typing at once, Tab goes on to the next cell, Escape leaves the
// cell for the table (and the table), a press on a cell focuses it, its grips
// select columns and rows, the plus strips add them, and the bar's remove
// buttons take them out. What is typed is in the rows' items, with the marks of
// the cell (the header is bold).
// Original: page.table.state and common.table.* used from a doc.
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
  async run({page, settle, checkpoint}) {
    page.on('console', m => { if (m.type() === 'error' && !m.text().includes('contentEditable')) console.log('console:', m.text().slice(0, 400)); });
    await page.locator('[aria-label="Open sidebar"]').first().click().catch(() => {});
    await page.waitForTimeout(800);
    const tableItems = async () => {
      const doc = await page.evaluate(() => window.__parity.document().data);
      return plain(reader.read(doc)).filter(i => (i['item-type'] === ':tb-head' || i['item-type'] === ':tb-row') && !i.deleted);
    };
    // The text of each live row, in order: [[cell texts by column order]].
    const grid = async () => {
      const items = await tableItems();
      const head = items.find(i => i['item-type'] === ':tb-head');
      const cols = Object.entries(head.data.cols).sort((a, b) => (a[1].idx < b[1].idx ? -1 : 1)).map(e => e[0]);
      const rows = items.filter(i => i['item-type'] === ':tb-row').sort((a, b) => (a.data.idx < b.data.idx ? -1 : 1));
      return {cols, rows: rows.map(r => cols.map(c => {
        const cell = r.data.cells?.[c];
        return cell ? Object.values(cell.blocks).map(b => JSON.stringify(b.content).match(/"[^":,\[\]]+"/g)?.map(s => s.slice(1, -1)).join('') ?? '').join('\n') : '';
      })), raw: rows};
    };
    const chrome = () => page.locator('[data-wc=table-chrome]').count();
    const grips = () => page.locator('[data-wc=table-grips]').count();
    const editor = () => page.locator('[data-wc=table-cell-editor]').count();

    await page.locator('[aria-label="Create new..."]').first().click({force: true});
    await page.waitForTimeout(800);
    await page.getByText('Doc', {exact: true}).first().click();
    await page.waitForTimeout(2000);
    await page.keyboard.type('Editing a table');
    await page.keyboard.press('Enter');
    await page.keyboard.type('/Table');
    await page.waitForTimeout(400);
    await page.keyboard.press('Enter');
    await settle();
    await page.waitForSelector('[data-wc=table-block]');
    assert.equal(await editor(), 1, 'the first cell has its editor at once');

    // Typing and Tab.
    for (const [i, text] of ['Head', 'Other', 'Body'].entries()) {
      if (i) { await page.keyboard.press('Tab'); await settle(); }
      await page.keyboard.type(text);
      await settle();
    }
    let g = await grid();
    assert.deepEqual(g.rows, [['Head', 'Other'], ['Body', '']], 'what is typed is in the cells');
    assert.ok(g.raw[0].data.cells[g.cols[0]].marks.includes(':b'), 'the header cell is bold');
    assert.ok(JSON.stringify(g.raw[0].data.cells[g.cols[1]].blocks).includes(':b'), 'the text typed in the header is bold');

    // Escape: the cell, then the table, then nothing.
    await page.keyboard.press('Escape');
    await settle();
    assert.equal(await editor(), 0, 'Escape leaves the cell');
    assert.equal(await grips(), 1, 'the cell is selected, with the grips');
    await page.keyboard.press('Escape');
    await settle();
    assert.equal(await grips(), 0, 'the table is selected, without grips');
    assert.equal(await chrome(), 1, 'but outlined');
    await page.keyboard.press('Escape');
    await settle();
    assert.equal(await chrome(), 0, 'Escape again lets the table go');

    // A press on a cell focuses it; typing on it starts its input; Enter does too.
    const cell = id => page.locator('[data-wc=table-block] [role=row]').nth(id[0] - 1).locator('[role=gridcell], [role=columnheader]').nth(id[1] - 1);
    await cell([2, 2]).click();
    await settle();
    assert.equal(await grips(), 1, 'a press on a cell selects it');
    assert.equal(await editor(), 0, 'without an editor');
    await page.keyboard.type('x');
    await settle();
    assert.equal(await editor(), 1, 'typing starts the input');
    g = await grid();
    assert.deepEqual(g.rows, [['Head', 'Other'], ['Body', 'x']], 'the character is the cell\'s text');
    await page.keyboard.press('Escape');
    await page.keyboard.press('ArrowLeft');
    await settle();
    await page.keyboard.press('Enter');
    await settle();
    await page.keyboard.type('!');
    await settle();
    g = await grid();
    assert.deepEqual(g.rows, [['Head', 'Other'], ['Body!', 'x']], 'arrows move the focus, Enter starts the input');

    // The plus strip under the table adds a row.
    await page.keyboard.press('Escape');
    await settle();
    const box = await page.locator('[id^=tbc-]').boundingBox();
    await page.mouse.click(box.x + box.width / 2, box.y + box.height + 20);
    await settle();
    g = await grid();
    assert.equal(g.rows.length, 3, 'the strip adds a row');
    // ... and the one at the right a column.
    await page.mouse.click(box.x + box.width + 20, box.y + box.height / 2);
    await settle();
    g = await grid();
    assert.equal(g.cols.length, 3, 'the strip adds a column');

    // Undo takes them back, one at a time.
    await page.keyboard.press('ControlOrMeta+z');
    await settle();
    g = await grid();
    assert.equal(g.cols.length, 2, 'undo takes the column out');
    await page.keyboard.press('ControlOrMeta+z');
    await settle();
    g = await grid();
    assert.equal(g.rows.length, 2, 'undo takes the row out');

    // Copy and paste of cells.
    await cell([2, 1]).click();
    await settle();
    await page.keyboard.press('ControlOrMeta+c');
    await cell([2, 2]).click();
    await settle();
    await page.keyboard.press('ControlOrMeta+v');
    await settle();
    g = await grid();
    assert.deepEqual(g.rows, [['Head', 'Other'], ['Body!', 'Body!']], 'the copied cell is pasted over the selected one');
    await page.keyboard.press('ControlOrMeta+z');
    await settle();
    g = await grid();
    assert.deepEqual(g.rows, [['Head', 'Other'], ['Body!', 'x']], 'undo takes the paste back');
    await checkpoint('before-grip');
    // A grip selects a column (the bar then removes it) or a row.
    const tbc = await page.locator('[id^=tbc-]').boundingBox();
    await page.mouse.click(tbc.x + 100, tbc.y - 20);
    await settle();
    // The bar of the selected column ends with its remove button, the More menu and the one that lets go.
    const remove = page.locator('[role=menubar] button').nth(-3);
    await remove.click();
    await settle();
    g = await grid();
    assert.deepEqual(g.rows, [['Other'], ['x']], 'the first column is gone');
    await page.keyboard.press('ControlOrMeta+z');
    await settle();
    g = await grid();
    assert.deepEqual(g.rows, [['Head', 'Other'], ['Body!', 'x']], 'undo brings it back');
    // A press on a cell, then a grip of a row selects the row; its remove button takes it out.
    await cell([2, 1]).click();
    await settle();
    await page.mouse.click(tbc.x - 20, tbc.y + 60);
    await settle();
    await remove.click();
    await settle();
    g = await grid();
    assert.equal(g.rows.length, 1, 'the row is removed');
  }
};
