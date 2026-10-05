import {tool, rest} from '../lib/ui.mjs';
// HTML from another app pasted into a note being edited: paragraphs and
// headings become blocks, bold, italic and links keep their marks, and
// lists keep their items and nesting.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.evaluate(() => {
      const html = '<h2>Title</h2><p>Some <b>bold</b>, <i>italic</i> and a <a href="https://example.com/x">link</a>.</p>' +
        '<ul><li>one</li><li>two<ul><li>nested</li></ul></li></ul>';
      return navigator.clipboard.write([new ClipboardItem({
        'text/html': new Blob([html], {type: 'text/html'}),
        'text/plain': new Blob(['Title\nSome bold, italic and a link.\none\ntwo\nnested'], {type: 'text/plain'})})]);
    });
    await tool(page, 'Sticky note');
    await page.mouse.click(1000, 650);
    await settle();
    await page.keyboard.type('Start ');
    await page.keyboard.press('ControlOrMeta+v');
    await settle();
    await rest(page);
    await checkpoint('pasted');
    await page.keyboard.press('Escape');
    await settle();
    await checkpoint('done');
  }
};
