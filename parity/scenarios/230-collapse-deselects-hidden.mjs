import {tool, rest} from '../lib/ui.mjs';
// Collapsing a node with its button leaves the selection of the nodes it
// hides (Jnf with V_c).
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
    await page.mouse.click(1100, 800);
    await settle();
    // Select the second leaf, then collapse its parent with the button.
    await page.mouse.click(886, 516);
    await settle();
    await page.mouse.move(800, 500, {steps: 6});
    await page.mouse.move(778, 492, {steps: 4});
    await settle();
    await page.mouse.down();
    await page.mouse.up();
    await settle();
    await page.mouse.move(1100, 800, {steps: 4});
    await rest(page);
    await checkpoint('collapsed');
  }
};
