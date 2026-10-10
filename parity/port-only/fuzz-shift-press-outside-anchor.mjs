// Found by parity/fuzz.mjs (docs mode): with the page's selection outside the doc (the workspace
// search field open), a shift-press in the doc extended that selection from out there: the editor
// had the focus and no caret in it (a stray caret drawn at the page's corner). The press places the
// caret, as a plain one does.
export default {
  async run({page, checkpoint, settle}) {
    await page.locator('[aria-label="Create new..."], [aria-label="Create new…"]').first().click({force: true});
    await page.getByText('Doc', {exact: true}).first().click();
    await page.waitForFunction(() => document.activeElement?.closest('[data-wc=page-viewport]'));
    await page.keyboard.type('Shift press');
    await page.keyboard.press('Enter');
    await page.keyboard.type('a paragraph to press on');
    await settle();
    await page.locator('[aria-label="Search"]').first().click();
    await settle();
    const para = page.locator('[data-wc=page-viewport] [data-block-id]').nth(1);
    const box = await para.boundingBox();
    await page.keyboard.down('Shift');
    await page.mouse.click(box.x + 40, box.y + box.height / 2);
    await page.keyboard.up('Shift');
    await settle();
    const state = await page.evaluate(() => {
      const editor = document.querySelector('[data-wc=page-viewport] [contenteditable=true]');
      const sel = getSelection();
      return {focused: editor.contains(document.activeElement), anchor: !!sel.anchorNode && editor.contains(sel.anchorNode), focus: !!sel.focusNode && editor.contains(sel.focusNode)};
    });
    if (state.focused && !(state.anchor && state.focus)) throw new Error(`the editor has the focus but the selection is outside it: ${JSON.stringify(state)}`);
    await checkpoint('pressed');
  }
};
