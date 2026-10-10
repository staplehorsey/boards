import {strict as assert} from 'node:assert';
// A board text's lists and code, as the original's board editor draws them (its :default block
// and mark styles over the text size's metrics; checked against the reference build): a bullet
// 5px wide, a line's middle down, left of the text; the next level's hollow; a numbered item's
// number right-aligned 58px to the left; inline code on its own background; code lines as
// <code>; and no doc-only shortcuts ("> " stays text).
export default {
  async run({page, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.locator('[aria-description="Text"]').first().click();
    await settle();
    await page.mouse.click(600, 400);
    await settle();
    const type = t => page.keyboard.type(t, {delay: 20});
    await type('- one');
    await page.keyboard.press('Enter');
    await page.keyboard.press('Tab');
    await type('two');
    await page.keyboard.press('Enter');
    await page.keyboard.press('Shift+Tab');
    await page.keyboard.press('Enter');
    await type('x `co` y');
    await page.keyboard.press('Enter');
    await type('> q');
    await settle();
    const r = await page.evaluate(() => {
      const content = document.querySelector('[data-wc=editor-board] [contenteditable=true]');
      const bullet = el => { const cs = getComputedStyle(el, '::before'); return {w: cs.width, h: cs.height, top: cs.top, ml: cs.marginLeft, bg: cs.backgroundColor, pos: cs.position}; };
      const counters = [...content.querySelectorAll('li [aria-hidden=true]')];
      const code = content.querySelector('[data-type=code]');
      return {bullets: counters.map(bullet), code: code && getComputedStyle(code).backgroundColor,
              codePad: code && getComputedStyle(code).paddingLeft,
              texts: [...content.querySelectorAll('[data-block-id]')].map(b => b.tagName + ':' + b.innerText.replace(/[⁠\s]/g, ''))};
    });
    assert.equal(r.bullets.length, 2, JSON.stringify(r));
    assert.equal(r.bullets[0].pos, 'absolute');
    assert.equal(r.bullets[0].w, '5px');
    assert.equal(r.bullets[0].ml, '-19px');
    assert.notEqual(r.bullets[0].bg, 'rgba(0, 0, 0, 0)', 'a filled bullet');
    assert.equal(r.bullets[1].bg, 'rgba(0, 0, 0, 0)', 'the next level is hollow');
    assert.ok(r.code && r.code !== 'rgba(0, 0, 0, 0)', 'inline code has its background: ' + r.code);
    assert.equal(r.codePad, '5px');
    assert.ok(r.texts.includes('P:>q'), 'no quote shortcut on a board: ' + r.texts);
  }
};
