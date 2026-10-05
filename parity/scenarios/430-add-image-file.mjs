import {rest} from '../lib/ui.mjs';
// The toolbar's file pickers add what they are given at the middle of the
// view: an image lands as a picture at its own size, any other file as a
// card with its type and size, and picking several files at once puts them
// one below the other.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    const png = await page.evaluate(async () => {
      const canvas = document.createElement('canvas');
      canvas.width = 240; canvas.height = 160;
      const g = canvas.getContext('2d');
      g.fillStyle = '#7cc4ff'; g.fillRect(0, 0, 240, 160);
      g.fillStyle = '#4f9d69'; g.beginPath(); g.moveTo(0, 160); g.lineTo(100, 40); g.lineTo(200, 160); g.fill();
      const blob = await new Promise(resolve => canvas.toBlob(resolve, 'image/png'));
      return Array.from(new Uint8Array(await blob.arrayBuffer()));
    });
    await page.locator('input[id^="upload-image-"]').first().setInputFiles({name: 'mountains.png', mimeType: 'image/png', buffer: Buffer.from(png)});
    await page.waitForTimeout(2000);
    await settle();
    await page.mouse.move(300, 850);
    await rest(page);
    await checkpoint('image');
    await page.keyboard.press('Escape');
    await settle();
    await page.locator('input[id^="upload-file-"]').first().setInputFiles({name: 'report.pdf', mimeType: 'application/pdf', buffer: Buffer.from('%PDF-1.4 sample')});
    await page.waitForTimeout(2000);
    await settle();
    await page.mouse.move(300, 850);
    await rest(page);
    await checkpoint('file');
    await page.keyboard.press('Escape');
    await settle();
    await page.locator('input[id^="upload-file-"]').first().setInputFiles([
      {name: 'notes.txt', mimeType: 'text/plain', buffer: Buffer.from('some notes')},
      {name: 'data.zip', mimeType: 'application/zip', buffer: Buffer.from('PK zipped')}
    ]);
    await page.waitForTimeout(2000);
    await settle();
    await page.mouse.move(300, 850);
    await rest(page);
    await checkpoint('several');
  }
};
