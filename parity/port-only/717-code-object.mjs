import {strict as assert} from 'node:assert';
import {items} from '../lib/doc.mjs';
// The code object's bar and paste: the Line numbers button is one undo step of
// its own, pasted code stays one block per line in one syntax, and the Syntax
// Highlighting menu of a selected (not edited) object sets all its code.
// Original: u1f, v1f (line numbers), A1f (the paste plugin), bHd (syntax).
const code = async page => {
  const o = (await items(page)).filter(i => i['item-type'] === 'object' && !i.deleted && i.data?.['object-type'] === 'code')[0];
  const blocks = Object.values(o.data.content).sort((a, b) => (a.idx < b.idx ? -1 : 1));
  return {numbers: o.data['line-numbers?'], gfx: JSON.stringify(o.data.gfx ?? o.data.rgfx), syntaxes: blocks.map(b => b.syntax), lines: blocks.map(b => (b.content ?? []).join(''))};
};

export default {
  async run({page, settle}) {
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
    await page.keyboard.press('Escape');
    await settle();
    let c = await code(page);
    assert.equal(c.numbers, true, 'line numbers are on');
    assert.deepEqual(c.lines, ['function f() {', '  return 1;', '}', '', 'f();'], 'one block per pasted line');
    assert.deepEqual(c.syntaxes, Array(5).fill('auto'), 'all in one syntax');
    assert.ok(c.gfx.includes('code-line-number') && c.gfx.includes('"5"'), 'the fifth line is numbered on the board');

    // The syntax menu of the selected object sets all of its code; one undo step.
    await page.locator('[aria-description="Syntax Highlighting"]').first().click();
    await settle();
    await page.getByText('Python', {exact: true}).first().click();
    await settle();
    c = await code(page);
    assert.deepEqual(c.syntaxes, Array(5).fill('python'), 'the syntax is set on every block');
    await page.keyboard.press('Control+z');
    await settle();
    c = await code(page);
    assert.deepEqual(c.syntaxes, Array(5).fill('auto'), 'undoing the syntax');
    assert.equal(c.numbers, true, 'the numbers stay');

    // Pasting into the code takes the syntax the code has.
    await page.locator('[aria-description="Syntax Highlighting"]').first().click();
    await settle();
    await page.getByText('Python', {exact: true}).first().click();
    await settle();
    await page.mouse.dblclick(900, 396);
    await page.waitForTimeout(800);
    await page.keyboard.press('Control+End');
    await page.evaluate(() => navigator.clipboard.writeText('# note\nprint(2)'));
    await page.keyboard.press('Control+v');
    await page.waitForTimeout(600);
    c = await code(page);
    assert.deepEqual(c.lines.slice(4), ['f();# note', 'print(2)'], 'the first pasted line joins the block, the next is a block of its own');
    assert.ok(c.syntaxes.every(s => s === 'python'), 'pasted lines take the code\'s syntax');
    await page.keyboard.press('Escape');
    await settle();

    // The numbers button is its own undo step.
    await page.locator('[aria-description="Line numbers"]').first().click();
    await settle();
    assert.ok(!(await code(page)).numbers, 'line numbers off');
    await page.keyboard.press('Control+z');
    await settle();
    assert.equal((await code(page)).numbers, true, 'undoing brings the numbers back');
  }
};
