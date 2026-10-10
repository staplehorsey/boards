// Found by parity/fuzz.mjs (docs mode, server-doc-3058): keys typed as an object is placed, before its
// editor mounts, were typed into it from the editor's mount effect, whose insert renders at once
// (flushSync). When the mount was itself rendered by a flushSync (another editor's insert), that
// effect ran inside React's commit, and React warned "flushSync was called from inside a lifecycle
// method". They go in just after the mount instead, still before any key typed after them.
export default {
  async run({page, checkpoint, settle}) {
    const errors = [];
    page.on('console', m => { if (m.type() === 'error') errors.push(m.text()); });
    await page.locator('[aria-description="Sticky note"]').first().click();
    await settle();
    // In one go: the press that places the sticky, a key before its editor is there, and a render
    // forced at once (as another editor's insert does), which mounts the editor.
    await page.evaluate(() => {
      const el = document.elementFromPoint(600, 400);
      const at = {clientX: 600, clientY: 400, bubbles: true, cancelable: true, button: 0, buttons: 1, pointerId: 1, isPrimary: true};
      el.dispatchEvent(new PointerEvent('pointerdown', at));
      el.dispatchEvent(new MouseEvent('mousedown', at));
      el.dispatchEvent(new PointerEvent('pointerup', {...at, buttons: 0}));
      el.dispatchEvent(new MouseEvent('mouseup', {...at, buttons: 0}));
      el.dispatchEvent(new MouseEvent('click', {...at, buttons: 0}));
      window.dispatchEvent(new KeyboardEvent('keydown', {key: 'q', bubbles: true, cancelable: true}));
      $CLJS.board.editor.views.caret_after_BANG_($CLJS.cljs.core.atom(null));
    });
    await settle();
    await page.waitForFunction(() => [...document.querySelectorAll('[id^="content-board-"]')].some(e => e.innerText.includes('q')), null, {timeout: 5000})
      .catch(() => { throw new Error('the key typed before the editor mounted is not in the sticky'); });
    if (errors.length) throw new Error('console errors: ' + errors.join(' | ').slice(0, 300));
    await checkpoint('typed');
  }
};
