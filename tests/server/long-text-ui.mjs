// Typing on in a text taller than the view: the view follows the caret down, a margin from the
// bottom, as the object grows (board.editor.views/scroll-to-caret!). It used to keep the whole
// object in view, top first: once the text was taller than the view, the caret ran off the bottom
// and each key went back to the object's top.
//
//   BOARDS_URL=http://localhost:8911 node tests/server/long-text-ui.mjs
import {assert, editing, login, run, step} from './lib.mjs';

await run('long text', async browser => {
  const {page} = await login(browser, 'LongTextUi');
  await page.waitForTimeout(1000);
  const caret = () => page.evaluate(() => {
    const s = getSelection(), r = s.getRangeAt(0).getBoundingClientRect();
    return {top: r.top, bottom: r.bottom, editorTop: document.activeElement.getBoundingClientRect().top, height: innerHeight};
  });

  for (const [key, what] of [['r', 'a shape'], ['t', 'a text']]) {
    await step(`${what}: the caret's line stays in view, the object growing down past the top`, async () => {
      await page.mouse.click(700, 300);
      await page.keyboard.press('Escape');
      await page.keyboard.press(key);
      await page.mouse.click(700, 300);
      await editing(page);
      let last;
      for (let i = 0; i < 40; i++) {
        await page.keyboard.type(`line ${i} of a long text`);
        await page.keyboard.press('Enter');
        await page.evaluate(() => new Promise(r => requestAnimationFrame(() => requestAnimationFrame(r))));
        last = await caret();
        assert.ok(last.bottom <= last.height - 20, `line ${i}: the caret (bottom ${last.bottom}) is in view (${last.height})`);
        assert.ok(last.top >= 48, `line ${i}: below the titlebar (${last.top})`);
      }
      assert.ok(last.editorTop < 0, `the view followed the text down (its top at ${last.editorTop})`);
      await page.keyboard.press('Escape');
    });
  }
});
