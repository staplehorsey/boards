// Typing on the cell that has the focus starts its input, the character typed
// being the first of the text; Escape leaves the input and the cell keeps its text.
// Original: the cell's ready editor (common.table.editor.state) takes the keyboard.
const docText = page => page.evaluate(() => JSON.stringify(window.__parity.document().data));

export default {
  async run({page, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(700, 500);
    await page.keyboard.press('w');
    await settle();
    await page.keyboard.press('e');
    await settle();
    await page.getByText('Table', {exact: true}).first().click();
    await settle();
    await page.mouse.move(400, 300);
    await settle();
    await page.mouse.down();
    await page.mouse.move(520, 340, {steps: 5});
    await page.mouse.move(701, 441, {steps: 5});
    await page.mouse.up();
    await settle();
    await page.mouse.click(450, 360);
    await settle();
    await page.waitForTimeout(500);
    await page.keyboard.type('Zed');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    const doc = await docText(page);
    if (!doc.includes('Zed')) throw new Error('the typed text did not reach the cell: ' + (doc.match(/.{0,30}Z.{0,30}/g) || []).join(' | ') + ' // ' + doc.length);
  }
};
