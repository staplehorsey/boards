import {tool, rest} from '../lib/ui.mjs';
// While a placement tool's placeholder is out, objects under the pointer
// don't get the usual hover outline; only the object the placeholder would
// go into may be highlighted (RMg with LMg).
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(900, 600);
    await page.keyboard.press('w');
    await settle();
    await tool(page, 'Frames');
    await settle();
    await page.mouse.move(900, 600);
    await settle();
    await page.keyboard.press('3');
    await settle();
    await page.mouse.move(80, 70);
    await settle();
    await page.waitForTimeout(300);
    await page.mouse.click(80, 70);
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(95, 160);
    await page.keyboard.press('n');
    await settle();
    await page.mouse.move(100, 170, {steps: 4});
    await settle();
    await rest(page);
    await checkpoint('over-frame', {doc: false});
    await page.mouse.move(1000, 600, {steps: 6});
    await settle();
    await rest(page);
    await checkpoint('away', {doc: false});
    await page.keyboard.press('Escape');
    await settle();
  }
};
