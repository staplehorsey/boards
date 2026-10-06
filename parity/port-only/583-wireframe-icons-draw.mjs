// Wireframe components draw their icons: an image, avatar and video each have one in the middle of
// the box, and a button, tag and input take one from the context bar's icon button.
import {decode} from '../lib/png.mjs';

// How many pixels of the clip differ clearly from its most common color.
const ink = async (page, clip) => {
  const {width, height, data} = decode(await page.screenshot({clip}));
  const counts = new Map();
  for (let i = 0; i < width * height; i++) {
    const k = (data[i * 4] >> 3) * 1024 + (data[i * 4 + 1] >> 3) * 32 + (data[i * 4 + 2] >> 3);
    counts.set(k, (counts.get(k) || 0) + 1);
  }
  const [background] = [...counts.entries()].sort((a, b) => b[1] - a[1])[0];
  return width * height - counts.get(background);
};

export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(700, 500);
    await page.keyboard.press('w');
    await settle();
    const place = async (key, x, y, text) => {
      await page.keyboard.press(key);
      await settle();
      await page.mouse.move(x, y);
      await settle();
      await page.mouse.click(x, y);
      await settle();
      if (text) await page.keyboard.type(text);
      await page.keyboard.press('Escape');
      await settle();
      await page.keyboard.press('Escape');
      await settle();
    };
    await place('g', 300, 400);
    await place('v', 700, 400);
    await page.mouse.move(1000, 850);
    await page.waitForTimeout(800);
    await checkpoint('media', {doc: false});
    // The image is 240x168 from (300,400): its icon is in the middle, the rest of the box is plain.
    const edge = {x: 310, y: 410, width: 40, height: 40};
    const middle = {x: 300 + 120 - 16, y: 400 + 84 - 16, width: 32, height: 32};
    if (await ink(page, edge) > 8) throw new Error('the corner of the image is not plain');
    if (await ink(page, middle) < 20) throw new Error('no icon in the middle of the image');

    // A button takes an icon from its context bar, which sits left of its text.
    await place('b', 300, 650, 'Go');
    await page.mouse.click(310, 662);
    await settle();
    await page.waitForTimeout(600);
    await page.locator('[data-wc=add-icon-option]').click();
    await page.waitForTimeout(500);
    await page.keyboard.type('search');
    await page.waitForTimeout(800);
    await page.locator('[data-wc=icon-button]').first().click();
    await page.waitForTimeout(800);
    await checkpoint('button-icon', {doc: false});
    // The button's gfx has the icon element, and its text moved right to make room.
    const doc = await page.evaluate(() => Object.values(window.__parity.document()).filter(v => typeof v === 'string').join('\n'));
    // (Keywords repeat as cache codes in the document, so look for the values: the name is stored
    // in the data and again in the icon element of the gfx, with the search that found it.)
    if ((doc.match(/"search"/g) || []).length < 3) throw new Error('the button has no icon element');
    if ((await ink(page, {x: 300, y: 652, width: 84, height: 36})) < 150) throw new Error('nothing drawn in the button');
  }
};
