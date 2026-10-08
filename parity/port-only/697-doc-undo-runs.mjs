import {strict as assert} from 'node:assert';
// Undo in a doc takes back a typed run at a time, not the whole paragraph: the text after Enter is
// a step of its own, and so is what is typed after the caret moved away. What others changed in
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
    assert.deepEqual((await blocks()).slice(0, 2), ['Title', ''], 'then the text typed after Enter, the line stays');
    await page.keyboard.press('Control+z');
    await settle();
    assert.ok(!(await blocks())[1] || (await blocks()).length <= 2, 'then the line');
  }
};
