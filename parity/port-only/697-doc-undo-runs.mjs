import {strict as assert} from 'node:assert';
// Undo in a doc takes back a typed run at a time, not the whole paragraph: a word run ends at a
// space, and what is typed after the caret moved away is a step of its own. The text typed after
// Enter goes with the line, as in the original (q2b: only whitespace after text, or Enter after
// text, starts a step). What others changed in
// the block meanwhile stays (tests/server/doc-concurrent.mjs).
export default {
  fixture: 'basic',
  async run({page, settle}) {
    await page.locator('[aria-label="Open sidebar"]').first().click().catch(() => {});
    await page.waitForTimeout(800);
    await page.locator('[aria-label="Create new..."]').first().click({force: true});
    await page.waitForTimeout(800);
    await page.getByText('Doc', {exact: true}).first().click();
    await page.waitForTimeout(2000);
    await page.keyboard.type('Title');
    await page.keyboard.press('Enter');
    await page.keyboard.type('Base ');
    await page.keyboard.type('one');
    await settle();
    const blocks = async () => (await page.locator('[data-wc=page-viewport] [data-block-id]').allInnerTexts()).map(t => t.replace(/[⁠​]/g, '').trimEnd());
    // The caret moves away and back: what follows is another step.
    await page.keyboard.press('Home');
    await page.waitForTimeout(300);
    await page.keyboard.press('End');
    await page.waitForTimeout(300);
    await page.keyboard.type(' two');
    await settle();
    assert.deepEqual((await blocks()).slice(0, 2), ['Title', 'Base one two'], 'typed');
    await page.keyboard.press('Control+z');
    await settle();
    assert.deepEqual((await blocks()).slice(0, 2), ['Title', 'Base one'], 'the last run is taken back');
    await page.keyboard.press('Control+z');
    await settle();
    assert.deepEqual((await blocks()).slice(0, 2), ['Title', 'Base'], 'then the word run after it');
    await page.keyboard.press('Control+z');
    await settle();
    assert.deepEqual(await blocks(), ['Title', ''], 'then the line with its text (the doc ends with an empty paragraph)');
    const caret = await page.evaluate(() => {
      const s = getSelection(), title = document.querySelector('[data-wc=editor-page] h1[data-block-id]');
      return title.contains(s.focusNode);
    });
    assert.ok(caret, 'the caret is back at the end of the title, where Enter was pressed');
  }
};
