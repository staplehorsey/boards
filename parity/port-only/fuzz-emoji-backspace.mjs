// Found by parity/fuzz.mjs (server mode): Backspace after an emoji in a doc took away half of it (one
// of its two UTF-16 units), leaving a broken character whose write the other browsers never took.
// A character is a code point, as a node of the original's text is: the emoji goes whole.
export default {
  async run({page, checkpoint, settle}) {
    await page.locator('[aria-label="Create new..."], [aria-label="Create new…"]').first().click({force: true});
    await page.getByText('Doc', {exact: true}).first().click();
    await page.waitForFunction(() => window.__parity.fuzz().fileType === 'page' && document.activeElement?.closest('[data-wc=page-viewport]'));
    await page.keyboard.type('Emoji');
    await page.keyboard.press('Enter');
    await page.keyboard.type('x😀');
    await settle();
    await page.keyboard.press('Backspace');
    await page.keyboard.type('y');
    await settle();
    const [first] = (await page.evaluate(() => window.__parity.fuzz())).blocks;
    if (first.text !== 'xy') throw new Error(`expected "xy" after deleting the emoji, got ${JSON.stringify(first.text)} (${[...first.text].map(c => c.codePointAt(0).toString(16))})`);
    // And forward: Delete before an emoji takes it whole.
    await page.keyboard.type('😀z');
    await page.keyboard.press('ArrowLeft');
    await page.keyboard.press('ArrowLeft');
    await page.keyboard.press('Delete');
    await settle();
    const [again] = (await page.evaluate(() => window.__parity.fuzz())).blocks;
    if (again.text !== 'xyz') throw new Error(`expected "xyz" after Delete before the emoji, got ${JSON.stringify(again.text)}`);
    await checkpoint('deleted');
  }
};
