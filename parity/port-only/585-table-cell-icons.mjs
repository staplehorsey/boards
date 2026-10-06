// A table cell takes an icon from its bar: it draws beside the text (left, or right once placed
// there), and Remove takes it off.
import {decode} from '../lib/png.mjs';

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
const docText = page => page.evaluate(() => Object.values(window.__parity.document()).filter(v => typeof v === 'string').join('\n'));

export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(700, 500);
    await page.keyboard.press('w');
    await settle();
    await page.keyboard.press('e');
    await settle();
    await page.getByText('Table', {exact: true}).first().click();
    await settle();
    await page.mouse.move(400, 300);
    await settle();
    await page.mouse.click(400, 300);
    await settle();
    await page.mouse.dblclick(440, 360);
    await settle();
    await page.keyboard.type('Body');
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(440, 360);
    await settle();
    await page.mouse.click(440, 360);
    await settle();
    await page.waitForTimeout(500);
    const before = await ink(page, {x: 400, y: 340, width: 100, height: 40});
    await page.locator('[data-wc=add-icon-option]').click();
    await page.waitForTimeout(500);
    await page.keyboard.type('house');
    await page.waitForFunction(() => document.querySelectorAll('[data-wc=icon-button]').length > 0, null, {timeout: 8000});
    await page.waitForTimeout(500);
    await page.locator('[data-wc=icon-button]').first().click();
    await page.waitForTimeout(800);
    await checkpoint('icon', {doc: false});
    if (!/"house"/.test(await docText(page))) throw new Error('the cell did not take the icon');
    const after = await ink(page, {x: 400, y: 340, width: 100, height: 40});
    if (after <= before) throw new Error(`no icon in the cell: ${before} -> ${after}`);
    // Right of the text, then off.
    await page.locator('[data-wc=add-icon-option]').click();
    await page.waitForTimeout(500);
    await page.locator('[data-wc=icon-placement-right]').click();
    await page.waitForTimeout(600);
    await page.getByRole('button', {name: 'Remove', exact: true}).click();
    await page.waitForTimeout(700);
    if (/"house"/.test(await docText(page))) throw new Error('the icon was not removed');
    await checkpoint('removed', {doc: false});
  }
};
