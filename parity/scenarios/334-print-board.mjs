import {place, rest} from '../lib/ui.mjs';
// Print (defmod-p) draws the board as an SVG in a hidden iframe and prints
// it. A headless browser prints nothing, so the iframe's document is what is
// checked: it holds an SVG with the sticky's text.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await place(page, settle, 'Sticky note', 600, 450, 'Print me');
    await page.keyboard.press('ControlOrMeta+p');
    await settle();
    await page.waitForTimeout(500);
    const frame = await page.evaluate(() => {
      const f = document.querySelector('iframe');
      const d = f?.contentDocument;
      return {frames: document.querySelectorAll('iframe').length, svg: !!d?.querySelector('svg'),
              text: [...(d?.querySelectorAll('text') ?? [])].map(t => t.textContent).join('').includes('Print me')};
    });
    if (frame.frames !== 1 || !frame.svg || !frame.text) throw new Error('print iframe: ' + JSON.stringify(frame));
    await rest(page);
    await checkpoint('printed', {doc: false});
  }
};
