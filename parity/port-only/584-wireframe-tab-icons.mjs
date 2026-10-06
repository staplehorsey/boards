// Wireframe tabs have an icon each: the mobile tabs come with one over their text; the icon of a
// tab being edited is picked from the context bar and sits left of its text.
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
    const pick = async (name, x, y) => {
      await page.keyboard.press('e');
      await settle();
      await page.getByText(name, {exact: true}).first().click();
      await settle();
      await page.mouse.move(x, y);
      await settle();
      await page.mouse.click(x, y);
      await settle();
    };
    await pick('Tabs, mobile', 300, 300);
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Escape');
    await page.mouse.move(1000, 850);
    await page.waitForTimeout(800);
    await checkpoint('mobile', {doc: false});
    // The coffee mug is over the text, in the middle of a tab 40-ish px wide, at its top.
    const mobile = await ink(page, {x: 300, y: 300, width: 60, height: 26});
    if (mobile < 30) throw new Error('no icon over the text of the mobile tab: ' + mobile);

    // Horizontal tabs: being edited as they are placed. Pick an icon for the tab.
    await pick('Tabs', 300, 600);
    // Right after being placed the tabs show their own bar; editing a tab again shows the text bar.
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.dblclick(310, 614);
    await settle();
    await page.waitForTimeout(600);
    const before = await ink(page, {x: 296, y: 598, width: 40, height: 40});
    await page.locator('[data-wc=add-icon-option]').click();
    await page.waitForTimeout(500);
    await page.keyboard.type('house');
    await page.waitForTimeout(800);
    await page.locator('[data-wc=icon-button]').first().click();
    await page.waitForTimeout(800);
    await checkpoint('tab-icon', {doc: false});
    const doc = await docText(page);
    if (!/"house"/.test(doc)) throw new Error('the tab did not take the icon');
    const after = await ink(page, {x: 296, y: 598, width: 40, height: 40});
    if (after <= before) throw new Error(`no icon beside the tab text: ${before} -> ${after}`);
  }
};
