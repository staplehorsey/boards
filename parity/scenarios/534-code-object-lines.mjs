// A code object on the board: the bar's Line numbers button (the gutter beside
// the code, one undo step), the Syntax Highlighting menu of a selected object
// (which sets all its code), and pasted code kept one block per line.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.waitForTimeout(500);
    await page.locator('[aria-description="Diagram shapes"]').first().click();
    await page.waitForTimeout(500);
    await page.mouse.click(42, 496);
    await page.mouse.move(500, 300);
    await page.mouse.click(500, 300);
    await page.waitForTimeout(1500);
    await page.locator('[aria-description="Line numbers"]').first().click();
    await settle();
    await page.evaluate(() => navigator.clipboard.writeText('function f() {\n  return 1;\n}\n\nf();'));
    await page.keyboard.press('Control+v');
    await page.waitForTimeout(600);
    await checkpoint('pasted-editing', {doc: false});
    await page.keyboard.press('Escape');
    await settle();
    await checkpoint('numbers-on');
    await page.locator('[aria-description="Syntax Highlighting"]').first().click();
    await settle();
    await checkpoint('syntax-menu', {doc: false});
    await page.getByText('Python', {exact: true}).first().click();
    await settle();
    await checkpoint('python');
    await page.keyboard.press('Control+z');
    await settle();
    await checkpoint('python-undone');
    await page.locator('[aria-description="Line numbers"]').first().click();
    await settle();
    await checkpoint('numbers-off');
  }
};
