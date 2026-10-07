// The export dialog offers "Export as: Frames" on a board with frames: Download saves a zip with one PNG per frame
// (or the one PNG for a single frame); "Selection only" is on when a frame is selected.
import assert from 'node:assert/strict';
import fs from 'node:fs';
import {tool, rest} from '../lib/ui.mjs';
import {items, objectsOfType} from '../lib/doc.mjs';

async function addFrame(page, settle, x, y) {
  await page.mouse.move(900, 600);
  await page.keyboard.press('w');
  await settle();
  await tool(page, 'Frames');
  await settle();
  await page.mouse.move(900, 600);
  await settle();
  await page.keyboard.press('1');
  await settle();
  await page.mouse.move(x, y);
  await settle();
  await page.waitForTimeout(300);
  await page.mouse.click(x, y);
  await settle();
  await page.keyboard.press('Escape');
  await settle();
  await page.keyboard.press('Escape');
  await settle();
}

// The names of the files in a zip, read from its central directory.
function zipNames(buf) {
  const end = buf.length - 22;
  assert.equal(buf.readUInt32LE(end), 0x06054b50, 'a zip');
  const count = buf.readUInt16LE(end + 10);
  let pos = buf.readUInt32LE(end + 16);
  const names = [];
  for (let i = 0; i < count; i++) {
    const n = buf.readUInt16LE(pos + 28);
    names.push(buf.toString('utf8', pos + 46, pos + 46 + n));
    pos += 46 + n + buf.readUInt16LE(pos + 30) + buf.readUInt16LE(pos + 32);
  }
  return names;
}

export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await addFrame(page, settle, 80, 70);
    // Without a second frame the select still lists the frames.
    await page.locator('[data-wc=share-menu-button]').click();
    await page.waitForTimeout(1000);
    await page.getByText('Export as').waitFor();
    await page.getByRole('listbox').click();
    await page.getByRole('option', {name: 'Frames'}).click();
    await page.waitForTimeout(500);
    assert.ok(await page.getByText('Content only').isVisible(), 'content only is an option of the frames export');
    assert.equal(await page.getByText('Include background').count(), 0);
    await checkpoint('frames', {doc: false});
    const [one] = await Promise.all([page.waitForEvent('download'), page.getByRole('button', {name: 'Download'}).click()]);
    assert.match(one.suggestedFilename(), /\.png$/, 'one frame is one image: ' + one.suggestedFilename());
    await page.keyboard.press('Escape');
    await settle();
    // Two frames come as a zip.
    await addFrame(page, settle, 700, 70);
    const all = await items(page);
    assert.equal(objectsOfType(all, 'frame').length, 2, 'two frames');
    await page.locator('[data-wc=share-menu-button]').click();
    await page.waitForTimeout(1000);
    await page.getByRole('listbox').click();
    await page.getByRole('option', {name: 'Frames'}).click();
    await page.waitForTimeout(300);
    const [zip] = await Promise.all([page.waitForEvent('download'), page.getByRole('button', {name: 'Download'}).click()]);
    assert.match(zip.suggestedFilename(), /\.zip$/, 'the frames are zipped: ' + zip.suggestedFilename());
    const names = zipNames(fs.readFileSync(await zip.path()));
    assert.equal(names.length, 2);
    assert.ok(/\(1\)\.png$/.test(names[0]) && /\(2\)\.png$/.test(names[1]), 'numbered images: ' + names.join(', '));
    // Print draws the board as an SVG in a document of its own.
    await page.keyboard.press('Escape');
    await settle();
    await page.locator('[data-wc=share-menu-button]').click();
    await page.waitForTimeout(800);
    await page.getByRole('tab', {name: 'Print'}).click();
    await page.waitForTimeout(800);
    const printed = await page.evaluate(() => {
      const f = [...document.querySelectorAll('body > iframe')].pop();
      return f?.contentDocument?.querySelector('svg')?.getAttribute('viewBox') ?? null;
    });
    assert.ok(printed, 'the print document holds the board as an svg');
    await rest(page);
    await checkpoint('done', {doc: false});
  }
};
