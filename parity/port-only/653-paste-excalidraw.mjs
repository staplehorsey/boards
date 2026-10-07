// Pasting drawings copied in Excalidraw: what the port makes of each sample (parity/fixtures/excalidraw-*)
// is what the reference makes of it: the objects' kinds, text, colors and where they lie to each other.
import assert from 'node:assert/strict';
import {readFixture, pasteClip, summarize} from '../lib/clipboard-apps.mjs';
import {items} from '../lib/doc.mjs';

const NAMES = ['excalidraw-basic', 'excalidraw-shapes', 'excalidraw-frame', 'excalidraw-mixed'];

export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.waitForTimeout(600);
    for (const name of NAMES) {
      const {clip, expected} = readFixture(name);
      assert.ok(expected, `${name} has what the reference made of it`);
      await page.mouse.click(1380, 940);
      await page.keyboard.press('Escape');
      await pasteClip(page, clip);
      await page.waitForTimeout(1200);
      const all = await items(page);
      const mine = all.filter(i => i['item-type'] === 'object' && !i.deleted);
      // Each paste adds to the board: the objects of this paste are the last ones added.
      const these = mine.slice(-expected.length).map(i => i.data);
      const got = summarize(these);
      if (JSON.stringify(got) !== JSON.stringify(expected)) { console.log('GOT ' + JSON.stringify(got)); console.log('EXP ' + JSON.stringify(expected)); }
      assert.deepEqual(got, expected, name);
      await checkpoint(name.replace('excalidraw-', ''), {doc: false});
      for (let i = 0; i < 4; i++) {
        await page.keyboard.press('Escape');
        await page.keyboard.press('ControlOrMeta+a');
        await page.keyboard.press('Delete');
        await settle();
      }
    }
  }
};
