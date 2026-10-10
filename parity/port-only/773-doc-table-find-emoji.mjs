import {strict as assert} from 'node:assert';
import {newDoc, readDoc} from '../lib/doc-editor.mjs';
// Keys of a doc's table, its search and its emoji menu, as the reference build shows them:
// - Tab from a cell outlines the next cell (typing then goes into it); no caret of the doc's is
//   drawn while a cell has the keyboard; down from the last row (once out of its text) goes to
//   the block after the table, and what is typed goes there;
// - mod-F opens the search in the doc with its field focused; a click in the doc closes it;
// - in the emoji menu (":smi"), down picks the next emoji and left keeps the menu.
export default {
  fixture: 'basic',
  async run({page, settle}) {
    await newDoc(page);
    await page.keyboard.type('T');
    await page.keyboard.press('Enter');
    await page.keyboard.type('/table');
    await page.keyboard.press('Enter');
    await settle();
    const strayCaret = () => page.evaluate(() => [...document.querySelectorAll('.synthetic-cursor [role=presentation]')]
      .some(c => c.getBoundingClientRect().height > 0));
    assert.equal(await strayCaret(), false, 'no caret of the doc is drawn while a cell is typed in');
    await page.keyboard.type('a1');
    await page.keyboard.press('Tab');
    await settle();
    assert.equal(await page.locator('[data-wc=table-cell-editor]').count(), 0, 'Tab outlines the next cell, not typing in it');
    await page.keyboard.type('b1');
    await page.keyboard.press('Tab');
    await page.keyboard.type('a2');
    await page.keyboard.press('Escape');
    await page.keyboard.press('ArrowDown');
    await settle();
    await page.keyboard.type('after');
    await settle();
    const doc = await page.evaluate(readDoc);
    assert.deepEqual(doc.blocks.slice(-2).map(b => b.text), ['after', ''], 'down from the last row leaves the table: ' + JSON.stringify(doc.blocks));
    assert.ok(doc.blocks.some(b => b.tag === 'div' && /a1/.test(b.text) && /b1/.test(b.text) && /a2/.test(b.text)), 'the cells kept their text: ' + JSON.stringify(doc.blocks));

    // The search.
    await page.keyboard.press('ControlOrMeta+f');
    await settle();
    assert.equal(await page.evaluate(() => document.activeElement.tagName), 'INPUT', 'mod-F focuses the search field');
    await page.keyboard.type('aft');
    await settle();
    assert.ok(await page.locator('[data-wc=doc-search-results]').count(), 'the doc is searched');
    const p = await page.locator('[data-wc=editor-page] [contenteditable=true] p').filter({hasText: 'after'}).first().boundingBox();
    await page.mouse.click(p.x + 5, p.y + p.height / 2);
    await settle();
    assert.equal(await page.locator('#search-views-popup').count(), 0, 'a click outside closes the search');

    // The emoji menu.
    await page.keyboard.press('End');
    await page.keyboard.type(' :smi');
    await settle();
    const selected = () => page.evaluate(() => document.querySelector('[data-wc=search-menu] [aria-selected=true]')?.innerText);
    const first = await selected();
    assert.ok(first, 'the emoji menu is open');
    await page.keyboard.press('ArrowDown');
    await settle();
    assert.notEqual(await selected(), first, 'down picks the next emoji');
    await page.keyboard.press('ArrowLeft');
    await settle();
    assert.ok(await selected(), 'left keeps the menu open');
    await page.keyboard.press('Escape');
  }
};
