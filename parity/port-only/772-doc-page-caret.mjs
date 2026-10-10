import {strict as assert} from 'node:assert';
import {newDoc} from '../lib/doc-editor.mjs';
// Where the doc's drawn caret is, checked against the original's (the reference build, recorded):
// - the page's viewport is as tall as its frame and scrolls (the original's measured height), so
//   focus mode's typewriter keeps the caret's line at the middle of the window;
// - the focus mode's Options button doesn't take the doc's caret;
// - the text size (mod =, mod -) moves the text, and the caret is drawn where it went;
// - the link menu (Add link) draws the selection, a pixel lower than its line, and the caret at
//   its end, while it has the keyboard.
const drawn = page => page.evaluate(() => {
  const c = [...document.querySelectorAll('.synthetic-cursor [role=presentation]')].map(e => e.getBoundingClientRect())
    .find(r => r.height > 0);
  return c ? {x: Math.round(c.left), y: Math.round(c.top), h: Math.round(c.height)} : null;
});
const caret = page => page.evaluate(() => {
  const r = getSelection().getRangeAt(0).getClientRects()[0];
  return r ? {x: Math.round(r.left), y: Math.round(r.top)} : null;
});

export default {
  fixture: 'basic',
  async run({page, settle}) {
    await newDoc(page);
    await page.keyboard.type('T');
    await page.keyboard.press('Enter');
    await page.keyboard.type('one two');
    await settle();
    const viewport = await page.evaluate(() => {
      const v = document.querySelector('[data-wc=page-viewport]');
      return [v.clientHeight, v.parentElement.clientHeight];
    });
    assert.equal(viewport[0], viewport[1], 'the viewport is as tall as its frame: ' + viewport);

    // Text size: the caret follows the text.
    for (const key of ['ControlOrMeta+=', 'ControlOrMeta+-', 'ControlOrMeta+-']) {
      await page.keyboard.press(key);
      await settle();
      const c = await caret(page), d = await drawn(page);
      assert.ok(d && Math.abs(d.x - c.x) <= 2 && Math.abs(d.y - c.y) <= 2, `${key}: the caret is drawn at ${JSON.stringify(d)}, the text's is at ${JSON.stringify(c)}`);
    }
    await page.keyboard.press('ControlOrMeta+=');
    await settle();

    // The link menu: the selection drawn, the caret at its end.
    for (let i = 0; i < 3; i++) await page.keyboard.press('Shift+ArrowLeft');
    await settle();
    await page.locator('[aria-description="Add link"]').first().click();
    await settle();
    const marks = await page.evaluate(() => [...document.querySelectorAll('[data-wc=editor-page] .us-55767f28')].map(e => e.getBoundingClientRect()).map(r => [Math.round(r.width), Math.round(r.height)]));
    assert.equal(marks.length, 1, 'one rect of selection: ' + JSON.stringify(marks));
    assert.ok(marks[0][0] > 10, 'it covers the word: ' + JSON.stringify(marks));
    assert.ok(await drawn(page), 'the caret is drawn at the end of the selection');
    await page.keyboard.press('Escape');
    await settle();

    // Focus mode: the caret's line at the middle; Options keeps the caret.
    await page.keyboard.press('End');
    await page.locator('[aria-description="Focus mode"]').first().click();
    await settle();
    const mid = await page.evaluate(() => innerHeight / 2);
    let c = await drawn(page);
    assert.ok(c && Math.abs(c.y + c.h / 2 - mid) <= 12, `the caret's line is at the middle (${mid}): ${JSON.stringify(c)}`);
    await page.locator('[aria-description="Options"]').first().click();
    await settle();
    assert.ok(await page.evaluate(() => !!document.activeElement.closest('[data-wc=editor-page]')), 'the doc keeps the keyboard');
    c = await drawn(page);
    assert.ok(c && Math.abs(c.y + c.h / 2 - mid) <= 12, 'the caret stays: ' + JSON.stringify(c));
    await page.keyboard.type('x');
    await settle();
    const texts = await page.evaluate(() => [...document.querySelectorAll('[data-wc=editor-page] [data-block-id]')].map(b => b.innerText));
    assert.ok(texts.some(t => /twox/.test(t)), 'typing goes on at the caret: ' + JSON.stringify(texts));
  }
};
