import {rest} from '../lib/ui.mjs';
// The context bar of a picture on a board: download, text, frame, scale to
// 100%, crop, rotate, flip and replace. Flipping mirrors it, turning it turns
// it about its middle, the frame is a white border around it (the rect grows
// by 8 on each side), and "Scale to 100%" gives it back its own size from the
// same top left corner.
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
    await page.locator('input[id^="upload-image-"]').first().setInputFiles({name: 'halves.png', mimeType: 'image/png', buffer: Buffer.from(png)});
    await page.waitForTimeout(2000);
    await settle();
    await page.mouse.move(300, 850);
    await rest(page);
    await checkpoint('image');
    const press = async name => {
      await page.locator(`[aria-description="${name}"]`).first().click();
      await settle();
      await page.mouse.move(300, 850);
      await rest(page);
    };
    await press('Flip horizontal');
    await checkpoint('flipped');
    await press('Rotate');
    await checkpoint('turned');
    await press('Flip horizontal');
    await checkpoint('flipped-turned');
    await press('Rotate'); await press('Rotate'); await press('Rotate');
    await press('Frame');
    await checkpoint('framed');
    await press('Frame');
    await checkpoint('unframed');
    // Make it larger by its corner handle, then back to 100%.
    await page.mouse.move(920, 644);
    await page.mouse.down();
    await page.mouse.move(1000, 700, {steps: 6});
    await page.mouse.up();
    await settle();
    await page.mouse.move(300, 850);
    await rest(page);
    await checkpoint('larger');
    await press('Scale to 100%');
    await checkpoint('scaled');
  }
};
