// Copying objects puts a picture of them on the clipboard for other apps: the HTML holds an <img> that
// is stored under the name the copy asked for, next to the objects the board itself pastes.
import assert from 'node:assert/strict';
import {tool} from '../lib/ui.mjs';

export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await tool(page, 'Sticky note');
    await page.mouse.click(500, 300);
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.evaluate(() => {
      window.addEventListener('copy', e => { window.__copied = e.clipboardData.getData('text/html'); });
    });
    await page.keyboard.press('ControlOrMeta+c');
    await settle();
    const html = await page.evaluate(() => window.__copied);
    assert.ok(html, 'copying puts HTML on the clipboard');
    assert.ok(html.includes('data-boards-objects'), 'the objects travel in it');
    const [, src] = html.match(/<img src="([^"]+)">/) ?? [];
    assert.ok(src, 'and a picture of them: ' + html.slice(-200));
    // The picture is drawn and stored a moment later.
    let type = null;
    for (let i = 0; i < 20 && type !== 'image/png'; i++) {
      await page.waitForTimeout(250);
      type = await page.evaluate(async url => {
        const res = await fetch(url);
        return res.ok ? res.headers.get('content-type') : null;
      }, src);
    }
    assert.equal(type, 'image/png', 'the picture is stored at ' + src);
    await checkpoint('copied', {doc: false});
  }
};
