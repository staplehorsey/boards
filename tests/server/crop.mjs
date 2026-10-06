// Cropping an image: the context bar's Crop button shows the whole picture
// with a crop rect to drag by its handles; Apply makes the rect the image's
// and its place in the picture the crop; undo, Cancel and reload behave.
//
//   BOARDS_URL=http://localhost:8297 node tests/server/crop.mjs
import {assert, login, objects, run, step, waitFor} from './lib.mjs';

const png = page => page.evaluate(async () => {
  const canvas = document.createElement('canvas');
  canvas.width = 300; canvas.height = 200;
  const g = canvas.getContext('2d');
  g.fillStyle = '#7cc4ff'; g.fillRect(0, 0, 300, 200);
  g.fillStyle = '#4f9d69'; g.beginPath(); g.moveTo(0, 200); g.lineTo(120, 40); g.lineTo(240, 200); g.fill();
  const blob = await new Promise(resolve => canvas.toBlob(resolve, 'image/png'));
  return Array.from(new Uint8Array(await blob.arrayBuffer()));
});
const image = async page => (await objects(page)).find(o => o.attachment && !o.deleted && o.attachment.state === 'completed');

await run('crop', async browser => {
  const {page} = await login(browser, 'Alice');
  await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
  await page.locator('input[id^="upload-image-"]').first()
    .setInputFiles({name: 'mountains.png', mimeType: 'image/png', buffer: Buffer.from(await png(page))});
  await waitFor(() => image(page), {message: 'the image'});

  await step('Crop shows the whole picture with handles; dragging one and applying crops', async () => {
    await page.keyboard.press('ControlOrMeta+a');
    await page.waitForTimeout(500);
    await page.locator('[data-wc="crop-button"]').click();
    await page.locator('[data-wc="crop-overlay"]').waitFor({state: 'attached'});
    assert.equal(await page.locator('[data-wc^="crop-handle-"]').count(), 8);
    const box = await page.locator('[data-wc="crop-handle-se"]').boundingBox();
    const x = box.x + box.width / 2, y = box.y + box.height / 2;
    await page.mouse.move(x, y);
    await page.mouse.down();
    await page.mouse.move(x - 40, y - 30, {steps: 5});
    await page.mouse.move(x - 90, y - 60, {steps: 5});
    await page.mouse.up();
    await page.locator('[data-wc="crop-apply"]').click();
    await page.locator('[data-wc="crop-overlay"]').waitFor({state: 'detached'});
    const cropped = await waitFor(async () => (await image(page))?.crop && await image(page), {message: 'the crop'});
    assert.ok(cropped.crop.width < 0.9 && cropped.crop.width > 0.2, JSON.stringify(cropped.crop));
    assert.ok(cropped.crop.height < 0.9 && cropped.crop.height > 0.2);
    assert.ok(Math.abs(cropped.rect.width - 300 * cropped.crop.width) < 1, 'the rect is the crop\'s part of 300 wide');
    assert.ok(Math.abs(cropped.rect.height - 200 * cropped.crop.height) < 1);
    assert.deepEqual([cropped.crop.x, cropped.crop.y], [0, 0], 'the top left stayed');
  });

  await step('undo takes the crop back, redo returns it, and the server keeps it', async () => {
    await page.locator('body').click({position: {x: 900, y: 650}});
    await page.keyboard.press('ControlOrMeta+z');
    await waitFor(async () => !(await image(page)).crop, {message: 'undone'});
    assert.equal((await image(page)).rect.width, 300);
    await page.keyboard.press('ControlOrMeta+Shift+z');
    await waitFor(async () => (await image(page)).crop, {message: 'redone'});
    await page.waitForTimeout(800);
    await page.reload();
    await waitFor(() => page.evaluate(() => window.__boards?.connected()), {message: 'reloaded'});
    const kept = await waitFor(async () => (await image(page))?.crop && await image(page), {message: 'the crop after a reload'});
    assert.ok(kept.rect.width < 300);
    // Back to the whole picture for the next step.
    await page.keyboard.press('ControlOrMeta+a');
    await page.locator('[data-wc="crop-button"]').click();
    await page.locator('[data-wc="crop-reset"]').click();
    await page.locator('[data-wc="crop-apply"]').click();
    await waitFor(async () => !(await image(page)).crop, {message: 'whole again'});
  });

  await step('Cancel leaves the image alone; Reset then Enter crops nothing', async () => {
    await page.keyboard.press('ControlOrMeta+a');
    await page.locator('[data-wc="crop-button"]').click();
    const box = await page.locator('[data-wc="crop-handle-e"]').boundingBox();
    await page.mouse.move(box.x + box.width / 2, box.y + box.height / 2);
    await page.mouse.down();
    await page.mouse.move(box.x - 80, box.y + box.height / 2, {steps: 5});
    await page.mouse.up();
    await page.locator('[data-wc="crop-cancel"]').click();
    assert.ok(!(await image(page)).crop);
    await page.keyboard.press('ControlOrMeta+a');
    await page.locator('[data-wc="crop-button"]').click();
    await page.locator('[data-wc="crop-reset"]').click();
    await page.keyboard.press('Enter');
    await page.locator('[data-wc="crop-overlay"]').waitFor({state: 'detached'});
    assert.ok(!(await image(page)).crop, 'the whole picture is no crop');
    assert.equal((await image(page)).rect.width, 300);
  });

  await step('Square keeps the crop square while a handle is dragged', async () => {
    await page.keyboard.press('ControlOrMeta+a');
    await page.locator('[data-wc="crop-button"]').click();
    const se = page.locator('[data-wc="crop-handle-se"]');
    const before = await se.boundingBox();
    await page.locator('[data-wc="crop-square"]').click();
    // Square takes the shorter side: the handle moves in before it is dragged.
    await waitFor(async () => { const b = await se.boundingBox(); return b && (Math.abs(b.x - before.x) > 5 || Math.abs(b.y - before.y) > 5); },
      {message: 'the square crop'});
    await page.waitForTimeout(200);
    const box = await se.boundingBox();
    await page.mouse.move(box.x + box.width / 2, box.y + box.height / 2);
    await page.mouse.down();
    await page.mouse.move(box.x - 20, box.y - 50, {steps: 5});
    await page.mouse.up();
    await page.locator('[data-wc="crop-apply"]').click();
    const o = await waitFor(async () => (await image(page))?.crop && await image(page), {message: 'the square crop'});
    assert.ok(Math.abs(o.rect.width - o.rect.height) < 1, `${o.rect.width} x ${o.rect.height}`);
    assert.ok(o.rect.width < 200 && o.rect.width >= 24);
  });
});
