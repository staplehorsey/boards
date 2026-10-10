// Found by parity/fuzz.mjs (docs mode): a table, an embed or a nested item in a doc draws a selection
// trap (an editable span holding one character), and React reported a contentEditable with
// children it manages for every such block.
export default {
  async run({page, checkpoint, settle}) {
    const errors = [];
    page.on('console', m => { if (m.type() === 'error') errors.push(m.text()); });
    await page.locator('[aria-label="Create new..."], [aria-label="Create new…"]').first().click({force: true});
    await page.getByText('Doc', {exact: true}).first().click();
    await page.waitForFunction(() => document.activeElement?.closest('[data-wc=page-viewport]'));
    await page.keyboard.type('Table doc');
    await page.keyboard.press('Enter');
    await page.keyboard.type('/table');
    await settle();
    await page.keyboard.press('Enter');
    await page.waitForSelector('[data-wc=table-block]');
    await settle();
    await checkpoint('table');
    if (errors.length) throw new Error('console errors: ' + errors.join(' | ').slice(0, 300));
  }
};
