import {rest} from '../lib/ui.mjs';
// A picture's caption: Enter (or the bar's text button) edits it under the
// picture, centered, in the picture's width; the context bar is the text bar
// without alignment; the object keeps the text, its box and an outline that
// takes in the caption.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    const png = await page.evaluate(async () => {
      const canvas = document.createElement('canvas');
      canvas.width = 200; canvas.height = 120;
      const g = canvas.getContext('2d');
      g.fillStyle = '#dc2828'; g.fillRect(0, 0, 100, 120);
      g.fillStyle = '#283cdc'; g.fillRect(100, 0, 100, 120);
      const blob = await new Promise(resolve => canvas.toBlob(resolve, 'image/png'));
      return Array.from(new Uint8Array(await blob.arrayBuffer()));
    });
    await page.waitForTimeout(800);
    await page.locator('input[id^="upload-image-"]').first().setInputFiles({name: 'halves.png', mimeType: 'image/png', buffer: Buffer.from(png)});
    await page.waitForTimeout(2000);
    await settle();
    await page.keyboard.press('Enter');
    await settle();
    await rest(page);
    await checkpoint('editing', {doc: false});
    await page.keyboard.type('Two halves');
    await settle();
    await rest(page);
    await checkpoint('typed', {doc: false});
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(300, 850);
    await rest(page);
    await checkpoint('caption');
  }
};
