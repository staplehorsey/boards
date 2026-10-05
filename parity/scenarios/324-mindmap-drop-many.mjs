import {tool, rest} from '../lib/ui.mjs';
// Two mind map nodes dragged together and dropped under a third land as its
// children in the board's order.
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
    await page.mouse.click(600, 432);
    await page.keyboard.down('Shift');
    await page.mouse.click(610, 360);
    await page.keyboard.up('Shift');
    await settle();
    await page.mouse.move(610, 360);
    await page.mouse.down();
    await page.mouse.move(660, 450, {steps: 8});
    await page.mouse.move(701, 504, {steps: 8});
    await settle();
    await page.mouse.up();
    await settle();
    await page.mouse.click(300, 850);
    await settle();
    await rest(page);
    await checkpoint('dropped');
  }
};
