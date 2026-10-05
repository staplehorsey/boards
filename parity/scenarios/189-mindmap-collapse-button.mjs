import {tool, rest} from '../lib/ui.mjs';
// A node's collapse button shows while the pointer is near it; clicking it
// collapses the node, and clicking the count badge expands it again. Over
// the button the cursor is the pointer.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await tool(page, 'Mind map');
    await page.mouse.click(500, 450);
    await settle();
    await page.keyboard.type('Root');
    await page.keyboard.press('Tab');
    await settle();
    await page.keyboard.type('Child');
    await page.keyboard.press('Tab');
    await settle();
    await page.keyboard.type('Leaf');
    await page.keyboard.press('Enter');
    await settle();
    await page.keyboard.type('Leaf 2');
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(1100, 800);
    await settle();
    await page.mouse.move(740, 492, {steps: 4});
    await page.mouse.move(778, 492, {steps: 4});
    await settle();
    await rest(page);
    await checkpoint('hover-button', {doc: false});
    await page.mouse.down();
    await page.mouse.up();
    await settle();
    await page.mouse.move(1100, 800, {steps: 4});
    await rest(page);
    await checkpoint('collapsed');
    await page.mouse.move(778, 492, {steps: 4});
    await page.mouse.down();
    await page.mouse.up();
    await settle();
    await page.mouse.move(1100, 800, {steps: 4});
    await rest(page);
    await checkpoint('expanded');
  }
};
