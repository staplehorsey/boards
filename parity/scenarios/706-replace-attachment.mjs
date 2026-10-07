import {rest} from '../lib/ui.mjs';
// Replace image: the bar's button opens the file picker, and the file picked
// takes the place of the picture (fitted in the old rect, around the same
// middle); the object stays the same one. A file replaces a file too.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    const png = (w, h, color) => page.evaluate(async ([w, h, color]) => {
      const canvas = document.createElement('canvas');
      canvas.width = w; canvas.height = h;
      const g = canvas.getContext('2d');
      g.fillStyle = color; g.fillRect(0, 0, w, h);
      const blob = await new Promise(resolve => canvas.toBlob(resolve, 'image/png'));
      return Array.from(new Uint8Array(await blob.arrayBuffer()));
    }, [w, h, color]);
    await page.waitForTimeout(800);
    await page.locator('input[id^="upload-image-"]').first().setInputFiles({name: 'wide.png', mimeType: 'image/png', buffer: Buffer.from(await png(240, 120, '#dc2828'))});
    await page.waitForTimeout(2000);
    await settle();
    await page.mouse.move(300, 850);
    await rest(page);
    await checkpoint('wide');
    const [chooser] = await Promise.all([
      page.waitForEvent('filechooser'),
      page.locator('[aria-description="Replace image"]').first().click()
    ]);
    await chooser.setFiles({name: 'tall.png', mimeType: 'image/png', buffer: Buffer.from(await png(100, 200, '#283cdc'))});
    await page.waitForTimeout(2000);
    await settle();
    await page.mouse.move(300, 850);
    await rest(page);
    await checkpoint('replaced');
    await page.keyboard.press('Control+z');
    await settle();
    await page.mouse.move(300, 850);
    await rest(page);
    await checkpoint('undone');
  }
};
