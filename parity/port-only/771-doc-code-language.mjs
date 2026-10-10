import {strict as assert} from 'node:assert';
import {newDoc} from '../lib/doc-editor.mjs';
// A code block's language is guessed as the original guesses it: highlight.js is given the
// languages in the order of their names, and of equally likely ones keeps the first. "let x = 1;
// // hi" is C# there (its "let" in the function color, "x" plain), not JavaScript.
export default {
  fixture: 'basic',
  async run({page, settle}) {
    await newDoc(page);
    await page.keyboard.type('T');
    await page.keyboard.press('Enter');
    await page.keyboard.type('```');
    await page.keyboard.type('let x = 1; // hi');
    await page.waitForFunction(() => globalThis.boardsShiki?.detect);
    await settle();
    assert.equal(await page.evaluate(() => boardsShiki.detect('auto', 'let x = 1; // hi')), 'csharp');
    const tokens = await page.evaluate(() => boardsShiki.tokenize('let x = 1; // hi', 'auto')[0]);
    assert.equal(tokens[0].color, 'color-prs-function', 'let: ' + JSON.stringify(tokens[0]));
    assert.ok(!tokens.some(t => t.start === 4), 'x is plain: ' + JSON.stringify(tokens));
  }
};
