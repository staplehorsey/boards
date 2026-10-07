// The board menu's Paste as offers the clipboard's text in other forms: as sticky notes (a note a
// line), a bulleted list, a table, plain text and markdown.
import assert from 'node:assert/strict';
import {rest} from '../lib/ui.mjs';
import {items, objectsOfType, textOf} from '../lib/doc.mjs';

async function pasteAs(page, settle, title, at) {
  await page.mouse.click(at[0], at[1], {button: 'right'});
  await settle();
  await page.waitForTimeout(300);
  await page.getByRole('menuitem').filter({hasText: /^Paste as/}).first().hover();
  await settle();
  await page.waitForTimeout(300);
  await page.getByRole('menuitem').filter({hasText: new RegExp('^' + title)}).first().click();
  await settle();
  await page.waitForTimeout(300);
}

export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.evaluate(() => navigator.clipboard.writeText('milk\neggs\nbread'));
    await pasteAs(page, settle, 'Sticky notes', [600, 500]);
    let all = await items(page);
    const notes = objectsOfType(all, 'simple-note');
    assert.deepEqual(notes.map(textOf).sort(), ['bread', 'eggs', 'milk'], 'a sticky note a line');
    await checkpoint('notes', {doc: false});

    await page.keyboard.press('Escape');
    await pasteAs(page, settle, 'Bulleted list', [600, 750]);
    all = await items(page);
    const list = objectsOfType(all, 'text').find(o => textOf(o) === 'milk\neggs\nbread');
    assert.ok(list, 'a text object of the lines');
    assert.deepEqual(Object.values(list.data.content).map(b => b.tag), ['ul', 'ul', 'ul']);
    await checkpoint('bullets', {doc: false});

    await page.keyboard.press('Escape');
    await pasteAs(page, settle, 'Table', [1000, 300]);
    all = await items(page);
    assert.equal(objectsOfType(all, 'fresh-table').length, 1);
    assert.equal(all.filter(i => i['item-type'] === 'tb-row').length, 3, 'a row a line');
    await rest(page);
    await checkpoint('table');
  }
};
