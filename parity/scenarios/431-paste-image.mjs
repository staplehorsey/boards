import {rest} from '../lib/ui.mjs';
// An image pasted from the clipboard lands in the middle of the view, at its
// own size, and is selected.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    const png = await page.evaluate(async () => {
      const canvas = document.createElement('canvas');
      canvas.width = 160; canvas.height = 120;
      const g = canvas.getContext('2d');
      g.fillStyle = '#ffd34d'; g.fillRect(0, 0, 160, 120);
      g.fillStyle = '#3b7d53'; g.fillRect(20, 20, 60, 60);
      const blob = await new Promise(resolve => canvas.toBlob(resolve, 'image/png'));
      return Array.from(new Uint8Array(await blob.arrayBuffer()));
    });
    await page.evaluate(bytes => {
      const dt = new DataTransfer();
      dt.items.add(new File([new Uint8Array(bytes)], 'pasted.png', {type: 'image/png'}));
      document.body.dispatchEvent(new ClipboardEvent('paste', {bubbles: true, cancelable: true, clipboardData: dt}));
    }, png);
    await page.waitForTimeout(2000);
    await settle();
    await page.mouse.move(300, 850);
    await rest(page);
    await checkpoint('pasted');
  }
};
