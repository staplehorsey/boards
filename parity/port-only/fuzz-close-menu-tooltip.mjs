// Found by parity/fuzz.mjs: the tooltip of the add menu's close button (and of a tool picker's
// unselect button) gave its shortcut as [["Esc"]], so the key was rendered as an <Esc> element:
// React errors and an empty key badge instead of "Esc".
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    const errors = [];
    page.on('console', m => { if (m.type() === 'error') errors.push(m.text()); });
    await page.mouse.move(800, 500);
    await page.keyboard.press('/');
    await settle();
    const close = page.locator('button:has(svg)').filter({has: page.locator('use[href*=close]')}).first();
    await close.hover();
    // The tooltip: the element whose text starts with "Close menu", and what it says.
    const tipText = () => page.evaluate(() => {
      const el = [...document.querySelectorAll('body *')].find(e => e.children.length > 0 && /^Close menu/.test(e.textContent) && e.textContent.length < 40);
      return el ? el.textContent : null;
    });
    await page.waitForFunction(() => document.body.innerText.includes('Close menu'));
    await checkpoint('tooltip', {doc: false});
    const text = await tipText();
    if (!/Esc/.test(text)) throw new Error(`the tooltip does not show the Esc key: ${JSON.stringify(text)}`);
    if (errors.length) throw new Error('console errors: ' + errors.join(' | ').slice(0, 300));
  }
};
