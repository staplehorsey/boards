// Pasting what other apps put on the clipboard: a link becomes a link object, a spreadsheet's
// rows a table, a web page's table and text their objects, and plain text its lines (a list's
// bullets and indentation kept).
import assert from 'node:assert/strict';
import {rest} from '../lib/ui.mjs';
import {items, objectsOfType, textOf} from '../lib/doc.mjs';

const paste = (page, data) => page.evaluate(({text, html}) => {
  const dt = new DataTransfer();
  if (text) dt.setData('text/plain', text);
  if (html) dt.setData('text/html', html);
  window.dispatchEvent(new ClipboardEvent('paste', {clipboardData: dt, bubbles: true, cancelable: true}));
}, data);

export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.click(700, 500);

    await paste(page, {text: 'https://example.com/a-page'});
    await settle();
    let all = await items(page);
    const links = objectsOfType(all, 'link');
    assert.equal(links.length, 1, 'a pasted address becomes a link object');
    assert.equal(links[0].data.url, 'https://example.com/a-page');
    await checkpoint('link', {doc: false});

    await page.keyboard.press('Escape');
    await paste(page, {text: 'Name\tRole\nAda\tEngineer\nGrace\tAdmiral'});
    await settle();
    all = await items(page);
    assert.equal(objectsOfType(all, 'fresh-table').length, 1, 'tabs make a table');
    const rows = all.filter(i => i['item-type'] === 'tb-row');
    assert.equal(rows.length, 3);
    const cells = rows.flatMap(r => Object.values(r.data.cells ?? {}).map(c => textOf({data: {content: c.blocks}})));
    assert.deepEqual(cells.sort(), ['Ada', 'Admiral', 'Engineer', 'Grace', 'Name', 'Role']);
    await checkpoint('tsv-table', {doc: false});

    await page.keyboard.press('Escape');
    await paste(page, {text: 'Shopping\n  - milk\n  - eggs\n\nDone'});
    await settle();
    all = await items(page);
    const lists = objectsOfType(all, 'text').filter(o => textOf(o).startsWith('Shopping'));
    assert.equal(lists.length, 1, 'plain text becomes a text object');
    assert.deepEqual(Object.values(lists[0].data.content).map(b => [b.tag, b.indent ?? 0]).sort(),
                     [['p', 0], ['p', 0], ['ul', 1], ['ul', 1]].sort(), 'a block a line, a list item indented');
    await checkpoint('list', {doc: false});

    await page.keyboard.press('Escape');
    await paste(page, {
      text: 'Report Quarter Sales Q1 10 Q2 12',
      html: '<p>Report</p><table><thead><tr><th>Quarter</th><th>Sales</th></tr></thead><tbody><tr><td>Q1</td><td>10</td></tr><tr><td>Q2</td><td>12</td></tr></tbody></table>'
    });
    await settle();
    all = await items(page);
    assert.equal(objectsOfType(all, 'fresh-table').length, 2, 'a page\'s table becomes a table');
    assert.ok(objectsOfType(all, 'text').some(o => textOf(o) === 'Report'), 'and its text a text object');
    assert.equal(all.filter(i => i['item-type'] === 'tb-row').length, 3 + 3);
    await rest(page);
    await checkpoint('html-table');
  }
};
