import {rest} from '../lib/ui.mjs';
// While an image is being cropped only the crop keys work: Escape closes the
// editing, Enter applies the crop (the :kb-mode/image-edit list).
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
    for (const [name, key] of [['closed', 'Escape'], ['applied', 'Enter']]) {
      await page.locator('[aria-description="Crop"], [aria-description="Crop image"]').first().click();
      await settle();
      await rest(page);
      await page.keyboard.press(key);
      await settle();
      await page.mouse.move(300, 850);
      await rest(page);
      await checkpoint(name, {doc: false});
    }
  }
};
