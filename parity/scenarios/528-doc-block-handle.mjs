import {rest} from '../lib/ui.mjs';
// A doc's block handle: it opens the block menu (turn the block into another
// type, the text stays) and drags the block to a new place.
const handleOf = async (page, text) => {
  const block = await page.getByText(text, {exact: true}).first().boundingBox();
  const hs = await page.locator('[aria-label="Change block"]').all();
  let best = null;
  for (const h of hs) {
    const b = await h.boundingBox();
    if (b && (!best || Math.abs(b.y + b.height / 2 - (block.y + block.height / 2)) < Math.abs(best.y + best.height / 2 - (block.y + block.height / 2)))) best = b;
  }
  return {x: best.x + best.width / 2, y: best.y + best.height / 2, block};
};
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.locator('[aria-label="Open sidebar"]').first().click().catch(() => {});
    await page.waitForTimeout(800);
    await page.locator('[aria-label="Create new..."]').first().click({force: true});
    await page.waitForTimeout(800);
    await page.getByText('Doc', {exact: true}).first().click();
    await page.waitForTimeout(2000);
    await page.keyboard.type('My title');
    for (const t of ['Para one', 'Para two', 'Para three']) {
      await page.keyboard.press('Enter');
      await page.keyboard.type(t);
    }
    await settle();
    // The menu: over the block, the block's text under it.
    await page.getByText('Para one', {exact: true}).first().hover();
    await page.waitForTimeout(400);
    let h = await handleOf(page, 'Para one');
    await page.mouse.click(h.x, h.y);
    await settle();
    await rest(page);
    await checkpoint('menu');
    await page.keyboard.type('hea');
    await settle();
    await page.waitForTimeout(500);
    await page.keyboard.press('ArrowDown');
    await page.waitForTimeout(300);
    await page.keyboard.press('Enter');
    await settle();
    await rest(page);
    await checkpoint('turned-into');
    // The drag: a block goes below the last one.
    await page.getByText('Para two', {exact: true}).first().hover();
    await page.waitForTimeout(400);
    h = await handleOf(page, 'Para two');
    const three = await page.getByText('Para three', {exact: true}).first().boundingBox();
    await page.mouse.move(h.x, h.y);
    await page.mouse.down();
    await page.mouse.move(h.x + 60, h.y + 10, {steps: 4});
    await page.mouse.move(three.x + 20, three.y + three.height - 2, {steps: 10});
    await page.waitForTimeout(300);
    await page.mouse.up();
    await settle();
    await rest(page);
    await checkpoint('dragged');
  }
};
