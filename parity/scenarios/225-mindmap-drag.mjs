import {tool, rest} from '../lib/ui.mjs';
// Dragging a mind map node: it moves under the node it is dropped beside
// (here Ccc under A), or to another place among its siblings.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await tool(page, 'Mind map');
    await page.mouse.click(400, 400);
    await settle();
    await page.keyboard.type('Root');
    await page.keyboard.press('Tab');
    await settle();
    await page.keyboard.type('A');
    for (const k of ['B', 'Ccc']) {
      await page.keyboard.press('ControlOrMeta+Enter');
      await settle();
      await page.keyboard.type(k);
    }
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(300, 850);
    await settle();
    await rest(page);
    await checkpoint('map');
    // Ccc (the top child) onto the right of A (the bottom one).
    await page.mouse.move(610, 360);
    await page.mouse.down();
    await page.mouse.move(650, 430, {steps: 8});
    await page.mouse.move(701, 504, {steps: 8});
    await settle();
    await page.waitForTimeout(400);
    await checkpoint('dragging', {doc: false});
    await page.mouse.up();
    await settle();
    await page.mouse.click(300, 850);
    await settle();
    await rest(page);
    await checkpoint('dropped');
    // B below A: it goes after A among the root's children.
    await page.mouse.move(600, 396);
    await page.mouse.down();
    await page.mouse.move(600, 470, {steps: 8});
    await page.mouse.move(598, 520, {steps: 8});
    await settle();
    await page.mouse.up();
    await settle();
    await page.mouse.click(300, 850);
    await settle();
    await rest(page);
    await checkpoint('reordered');
    // Ccc dragged off on its own becomes a map's root.
    await page.mouse.move(735, 396);
    await page.mouse.down();
    await page.mouse.move(800, 600, {steps: 8});
    await page.mouse.move(900, 700, {steps: 8});
    await settle();
    await page.mouse.up();
    await settle();
    await page.mouse.click(300, 850);
    await settle();
    await rest(page);
    await checkpoint('detached');
  }
};
