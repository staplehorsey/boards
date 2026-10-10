// Found by parity/fuzz.mjs: hovering a selected sticky's quick-add button draws a copy of the note
// in an overlay from its stored drawing, whose :hover-props (read only by the canvas painter)
// reached the DOM and React reported an unknown `hoverProps` attribute on every hover.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    const errors = [];
    page.on('console', m => { if (m.type() === 'error') errors.push(m.text()); });
    // A sticky dragged out with the sticky tool, released over its own quick-add button.
    await page.keyboard.press('s');
    await page.mouse.move(1073, 403);
    await page.mouse.down();
    await page.mouse.move(1204, 412, {steps: 8});
    await page.mouse.up();
    await settle();
    await checkpoint('hovered', {doc: false});
    if (errors.length) throw new Error('console errors: ' + errors.join(' | ').slice(0, 400));
  }
};
