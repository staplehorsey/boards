// The icon tool: pick an icon in the toolbar's picker (searching for it), then click the board to
// place it. The icon is an object of the board that draws (its pixels differ from the empty board).
import {tool} from '../lib/ui.mjs';

// The document is transit JSON: an icon object has the keyword :icon as its :object-type and the
// picked name as its :icon-name.
const placedIcons = async (page, name) => page.evaluate(n => {
  const doc = window.__parity.document();
  const text = Object.values(doc).filter(v => typeof v === 'string').join('\n');
  return {objects: (text.match(/"~:icon"/g) || []).length, named: text.includes('"' + n + '"')};
}, name);

export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await tool(page, 'Icon');
    await page.waitForTimeout(800);
    await page.keyboard.type('heart');
    await page.waitForTimeout(800);
    await checkpoint('picker', {doc: false});
    const buttons = page.locator('[data-wc=icon-button]');
    if (!(await buttons.count())) throw new Error('no icons listed for "heart"');
    await buttons.first().click();
    await page.waitForTimeout(500);
    // The placeholder follows the pointer: an icon drawn on the board before it is placed.
    await page.mouse.move(900, 600);
    await page.mouse.move(1000, 650);
    await page.waitForTimeout(400);
    await checkpoint('placeholder', {doc: false});
    const before = await placedIcons(page, 'heart');
    if (before.objects) throw new Error('the placeholder is already in the document');
    await page.mouse.click(1000, 650);
    await settle();
    await page.waitForTimeout(500);
    const placed = await placedIcons(page, 'heart');
    if (placed.objects !== 1) throw new Error('expected one placed icon object, got ' + placed.objects);
    if (!placed.named) throw new Error('the placed icon is not the heart');
    await checkpoint('placed');
    // The icon's pixels are on the canvas where it was placed.
    const png = await page.screenshot({clip: {x: 952, y: 602, width: 96, height: 96}});
    if (png.length < 700) throw new Error('nothing drawn where the icon was placed');
  }
};
